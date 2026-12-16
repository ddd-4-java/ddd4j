"""在专用样例库上验证商品调价、成交快照、支付幂等、履约和租户隔离。会写入测试数据。"""
import argparse
import json
import os
import uuid
from urllib.error import HTTPError
from urllib.request import Request, urlopen


def require(condition, message):
    # 即使启用了 python -O，探针也必须执行所有请求和校验。
    if not condition:
        raise AssertionError(message)


def check_allow(headers):
    """检查所有 Allow 行，防止重复响应头掩盖仍开放的写入口。"""
    methods = {method.strip().upper() for value in headers for method in value.split(",")}
    require("GET" in methods and methods <= {"GET", "HEAD", "OPTIONS"},
            "POST /api/orders 的 405 响应必须允许 GET 且不允许写操作")


def check_snapshot(order, price):
    require(order["grossAmountCent"] == 2 * price, "订单总额与成交单价不一致")
    require(len(order["items"]) == 1, "订单明细条数不一致")
    item = order["items"][0]
    require(item["unitPriceCent"] == price, "订单明细单价未保留成交时价格")
    require(item["productNameSnapshot"] == "Lunch", "订单商品名称快照不一致")


def check(base, prefix="/api", cqrs=False, auth_headers=None, check_legacy_routes=False, *,
          spring_mvc=False, tenant_id=None):
    member_scope = spring_mvc and bool(auth_headers)
    if member_scope:
        if not tenant_id or tenant_id != tenant_id.strip() or len(tenant_id) > 32:
            raise ValueError("Spring 鉴权模式需要有效的授权租户")
    elif tenant_id is not None:
        raise ValueError("仅 Spring 鉴权模式可以选择固定租户")
    run_id = uuid.uuid4().hex[:20]
    tenant = tenant_id or "demo-" + run_id
    # 认证应用只允许访问账户所属租户，在同一租户重复执行时要隔离业务编号。
    suffix = "-" + run_id if member_scope else ""
    product = "LUNCH" + suffix
    sku = "LUNCH-1" + suffix
    first = "orders/T001" + suffix
    second = "orders/T002" + suffix
    management = "/api" if spring_mvc else prefix

    def request(method, path, expected, body=None, tenant_id=tenant, decode=True, idempotency_key=None):
        headers = {"X-Tenant-Id": tenant_id, "Content-Type": "application/json"}
        if idempotency_key is not None:
            headers["Idempotency-Key"] = idempotency_key
        headers.update(auth_headers or {})
        data = json.dumps(body).encode() if body is not None else None
        endpoint = path if path.startswith("/") else prefix + "/" + path
        req = Request(base.rstrip("/") + endpoint, data=data, headers=headers, method=method)
        try:
            response = urlopen(req, timeout=15)
        except HTTPError as error:
            response = error
        with response:
            raw = response.read()
            require(response.status == expected, f"{method} {endpoint} 期望 HTTP {expected}，实际 {response.status}")
            if expected == 405:
                check_allow(response.headers.get_all("Allow", []))
            if not decode:
                return None
            value = json.loads(raw)
            if not spring_mvc:
                return value
            code = expected if expected >= 400 else 200
            require(isinstance(value, dict) and value.get("code") == code and isinstance(value.get("msg"), str),
                    f"{method} {endpoint} 期望 Spring 统一响应且 code 为 {code}")
            if expected < 400:
                require(value.get("data") is not None, f"{method} {endpoint} 缺少 data")
            return value.get("data")

    if member_scope:
        member = request("GET", "/auth/me", 200)
        require(member.get("tenantId") == tenant, "请求租户与该账号获准访问的租户不一致")
        require(member.get("loginId") == "writer" and member.get("operatorId") == 1002,
                "请使用示例应用中具有交易写权限的 writer 账号")

    goods = {"spuName": "Lunch", "skuCode": sku, "skuName": "Weekday", "salePriceCent": 1250, "shopId": 7}
    request("POST", "goods/" + product, 201, goods)
    require(request("GET", "goods/" + product, 200)["skus"][0]["skuCode"] == sku, "商品规格编码不一致")
    order = {"shopId": 7, "items": [{"skuCode": sku, "quantity": 2}]}
    request("POST", first, 201, order)
    if cqrs:
        request("GET", first, 404)
        request("POST", "projections/" + first, 200)
    check_snapshot(request("GET", first, 200), 1250)
    request("PUT", f"{management}/goods/{product}/skus/prices", 200, {"prices": {sku: 1800}})
    check_snapshot(request("GET", first, 200), 1250)
    check_snapshot(request("POST", second, 201, order), 1800)

    payment_key = uuid.uuid4().hex
    payment_path = first + "/payment"
    request("POST", payment_path, 400, {"paidAmountCent": 2500})
    request("POST", payment_path, 409, {"paidAmountCent": 2499}, idempotency_key=payment_key)
    payment = request("POST", payment_path, 200, {"paidAmountCent": 2500}, idempotency_key=payment_key)
    require(payment["orderState"] == "CONFIRMED" and payment["paidAmountCent"] == 2500, "旧单支付金额或状态错误")
    replay = request("POST", payment_path, 200, {"paidAmountCent": 2500}, idempotency_key=payment_key)
    require(replay == payment, "幂等重试结果与首次支付不一致")
    require(not {"paymentKeyHash", "paymentConfirmedBy", "paymentConfirmedTime"}.intersection(payment),
            "接口不应返回内部支付凭据")
    request("POST", payment_path, 409, {"paidAmountCent": 2500}, idempotency_key=payment_key + "-new")
    request("POST", payment_path, 409, {"paidAmountCent": 2499}, idempotency_key=payment_key)
    if cqrs:
        require(request("GET", first, 200)["orderState"] == "AWAITING_PAYMENT", "手动投影前读侧不应更新")
        request("POST", "projections/" + first, 200)
    paid = request("GET", first, 200)
    require(paid["paidAmountCent"] == 2500, "已支付订单实付金额错误")
    check_snapshot(paid, 1250)
    require(request("POST", first + "/fulfill", 200)["fulfillmentState"] == "FULFILLED", "订单履约失败")
    require(request("POST", payment_path, 200, {"paidAmountCent": 2500}, idempotency_key=payment_key) == payment,
            "履约后的支付重放必须保留首次确认结果和审计")
    if cqrs:
        request("POST", "projections/" + first, 200)
    require(request("GET", first, 200)["fulfillmentState"] == "FULFILLED", "订单履约状态未保留")
    if not auth_headers:
        require(request("POST", second + "/cancel", 200)["orderState"] == "CANCELLED", "订单取消失败")
        if cqrs:
            request("POST", "projections/" + second, 200)
        require(request("GET", second, 200)["orderState"] == "CANCELLED", "取消状态未保留")
    request("POST", first, 409, order)
    request("GET", first, 403 if member_scope else 404, tenant_id="other-" + run_id)
    if check_legacy_routes:
        former_order = {"orderNo": "LEGACY", "buyerId": "demo", "buyerName": "Legacy"}
        request("POST", "/orders", 404, former_order, decode=False)
        request("POST", "/api/orders", 405 if management == "/api" else 404, former_order, decode=False)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base_url", help="宿主部署根地址，可含 WAR 应用路径，不含交易路由前缀")
    parser.add_argument("--mode", choices=("default", "cqrs", "auth"), default="default")
    parser.add_argument("--spring-mvc", action="store_true", help="校验 Spring XML 样例的统一响应和管理路由")
    parser.add_argument("--tenant-id", help="Spring 鉴权样例的授权租户，与服务端 SAMPLE_TENANT_ID 一致")
    parser.add_argument("--auth-header", help="认证请求头名称，完整头值从 CATALOG_TEST_TOKEN 读取")
    parser.add_argument("--check-legacy-routes", action="store_true", help="验证旧创建地址已移除，保留订单分页 GET")
    args = parser.parse_args(argv)
    if args.mode == "auth" and not args.auth_header:
        parser.error("鉴权模式需要 --auth-header")
    if args.spring_mvc and args.mode == "auth":
        if not args.tenant_id or args.tenant_id != args.tenant_id.strip() or len(args.tenant_id) > 32:
            parser.error("Spring 鉴权模式需要 --tenant-id 指定 1 到 32 个字符的授权租户")
    elif args.tenant_id is not None:
        parser.error("--tenant-id 仅用于 --spring-mvc --mode auth")
    auth_headers = {}
    if args.auth_header:
        token = os.environ.get("CATALOG_TEST_TOKEN")
        if not token:
            parser.error("请在 CATALOG_TEST_TOKEN 中提供完整的认证头值")
        auth_headers[args.auth_header] = token
    check(args.base_url, "/api" if args.mode == "default" else "/orders/catalog",
          args.mode == "cqrs", auth_headers, args.check_legacy_routes,
          spring_mvc=args.spring_mvc, tenant_id=args.tenant_id)
    print("商品调价、订单成交快照、支付幂等、履约及租户隔离通过")


if __name__ == "__main__":
    main()
