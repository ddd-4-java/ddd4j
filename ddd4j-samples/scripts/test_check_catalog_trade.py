"""用模拟 HTTP 响应验证探针本身，不访问真实演示库。"""
import io
import json
import os
import unittest
from contextlib import redirect_stderr
from email.message import Message
from unittest.mock import patch
from urllib.error import HTTPError

import check_catalog_trade as probe


def response(status, data=None, *, spring=False, allow=()):
    headers = Message()
    for value in allow:
        headers["Allow"] = value
    if spring:
        data = {"code": status if status >= 400 else 200, "msg": "测试", "data": data}
    body = io.BytesIO(json.dumps(data).encode())
    if status >= 400:
        raise HTTPError("http://localhost", status, "测试", headers, body)
    body.status = status
    body.headers = headers
    return body


def snapshot(price, state="AWAITING_PAYMENT"):
    return {"grossAmountCent": 2 * price, "orderState": state,
            "items": [{"productNameSnapshot": "Lunch", "unitPriceCent": price}]}


class CatalogProbeTest(unittest.TestCase):
    def test_spring_requires_matching_tenant_before_writing(self):
        with patch.object(probe, "urlopen", return_value=response(200, {
                "loginId": "writer", "operatorId": 1002, "tenantId": "other"}, spring=True)) as send:
            with self.assertRaises(AssertionError):
                probe.check("http://localhost", "/orders/catalog", auth_headers={"satoken": "demo"},
                            spring_mvc=True, tenant_id="shop-a")
        self.assertEqual(1, send.call_count)
        self.assertEqual("/auth/me", send.call_args.args[0].selector)
        self.assertEqual("GET", send.call_args.args[0].method)

    def test_rejects_incomplete_spring_auth_cli(self):
        with redirect_stderr(io.StringIO()), patch.dict(os.environ, {"CATALOG_TEST_TOKEN": "demo"}):
            args = ["http://localhost", "--mode", "auth", "--spring-mvc"]
            for extra in (["--auth-header", "Cookie"], ["--tenant-id", "shop-a"]):
                with self.subTest(extra=extra), self.assertRaises(SystemExit):
                    probe.main(args + extra)

    def test_spring_rejects_raw_or_incomplete_envelopes(self):
        for bad in ({"skuCode": "raw"}, {"code": 200, "data": {}}, {"code": 201, "msg": "x", "data": {}},
                    {"code": 200, "msg": "x"}):
            with self.subTest(body=bad), patch.object(probe, "urlopen", return_value=response(201, bad)):
                with self.assertRaises(AssertionError):
                    probe.check("http://localhost", spring_mvc=True)

    def test_price_change_must_not_reprice_existing_order_or_its_items(self):
        changed = snapshot(1800)
        wrong_unit_price = snapshot(1250)
        wrong_unit_price["items"][0]["unitPriceCent"] = 1800
        for invalid in (changed, wrong_unit_price):
            with self.subTest(invalid=invalid), self.assertRaises(AssertionError):
                probe.check_snapshot(invalid, 1250)
        with self.assertRaises(AssertionError):
            probe.check_snapshot(snapshot(1250), 1800)

    def test_legacy_allow_requires_exact_get_and_no_write_method(self):
        for allow in ((), ("POST",), ("GET", "POST"), ("GET, PUT",), ("TARGET",)):
            with self.subTest(allow=allow), self.assertRaises(AssertionError):
                probe.check_allow(allow)
        probe.check_allow(("GET",))
        probe.check_allow(("HEAD, GET", "OPTIONS"))

    def test_smoke_flow_for_raw_hosts_and_four_xml_wars(self):
        for spring, mode, header in ((False, "default", None), (False, "cqrs", None),
                                     (False, "auth", "Authorization"), (True, "default", None),
                                     (True, "cqrs", None), (True, "auth", "satoken"), (True, "auth", "Cookie")):
            with self.subTest(spring=spring, mode=mode, header=header):
                self.exercise(spring, mode, header)

    def exercise(self, spring, mode, header):
        auth = mode == "auth"
        cqrs = mode == "cqrs"
        fixed = spring and auth
        responses = []
        if fixed:
            responses.append((200, {"tenantId": "shop-a", "loginId": "writer", "operatorId": 1002}))
        replies = [(201, {}), (200, {}), (201, snapshot(1250))]
        if cqrs:
            replies += [(404, None), (200, snapshot(1250))]
        replies += [(200, snapshot(1250)), (200, {}), (200, snapshot(1250)), (201, snapshot(1800))]
        payment = {"orderState": "CONFIRMED", "paidAmountCent": 2500}
        replies += [(400, None), (409, None), (200, payment), (200, payment), (409, None), (409, None)]
        if cqrs:
            replies += [(200, snapshot(1250)), (200, payment)]
        fulfilled = {"fulfillmentState": "FULFILLED"}
        replies += [(200, {**snapshot(1250), **payment}), (200, fulfilled), (200, payment)]
        if cqrs:
            replies.append((200, fulfilled))
        replies.append((200, fulfilled))
        if not auth:
            cancelled = {"orderState": "CANCELLED"}
            replies.append((200, cancelled))
            if cqrs:
                replies.append((200, cancelled))
            replies.append((200, cancelled))
        replies += [(409, None), (403 if fixed else 404, None)]
        responses.extend(replies)
        sku = None
        payment_keys = []
        price_changes = []
        legacy = []

        def send(request, timeout):
            nonlocal sku
            path = request.selector
            if header:
                self.assertEqual("demo", request.get_header(header.capitalize()))
            if path in ("/war/orders", "/war/api/orders"):
                legacy.append(path)
                if path == "/war/api/orders" and (spring or mode == "default"):
                    return response(405, allow=("GET, HEAD",))
                return response(404)
            if fixed:
                if len(responses) == 1:
                    self.assertNotEqual("shop-a", request.get_header("X-tenant-id"))
                else:
                    self.assertEqual("shop-a", request.get_header("X-tenant-id"))
            if path.endswith("/payment"):
                payment_keys.append(request.get_header("Idempotency-key"))
            status, data = responses.pop(0)
            if request.method == "POST" and "/goods/" in path:
                prefix = "/war/api" if mode == "default" else "/war/orders/catalog"
                self.assertTrue(path.startswith(prefix + "/goods/"))
                sku = json.loads(request.data)["skuCode"]
            if request.method == "GET" and "/goods/" in path:
                data = {"skus": [{"skuCode": sku}]}
            if request.method == "PUT":
                price_changes.append(path)
                self.assertEqual({"prices": {sku: 1800}}, json.loads(request.data))
            return response(status, data, spring=spring)

        args = ["http://localhost/war", "--mode", mode, "--check-legacy-routes"]
        if spring:
            args.append("--spring-mvc")
        if header:
            args.extend(["--auth-header", header])
        if fixed:
            args.extend(["--tenant-id", "shop-a"])
        with patch.dict(os.environ, {"CATALOG_TEST_TOKEN": "demo"}), patch.object(probe, "urlopen", send), \
                patch("builtins.print"):
            probe.main(args)
        self.assertFalse(responses)
        self.assertEqual(7, len(payment_keys))
        self.assertIsNone(payment_keys[0])
        self.assertTrue(payment_keys[1])
        self.assertEqual([payment_keys[1]] * 4, [payment_keys[i] for i in (2, 3, 5, 6)])
        self.assertNotEqual(payment_keys[1], payment_keys[4])
        self.assertEqual(["/war/orders", "/war/api/orders"], legacy)
        self.assertEqual(1, len(price_changes))
        self.assertTrue(price_changes[0].startswith("/war/api/goods/" if spring or mode == "default"
                                                   else "/war/orders/catalog/goods/"))


if __name__ == "__main__":
    unittest.main()
