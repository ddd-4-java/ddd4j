"""公开 JVM 类型映射只允许政策中逐项批准的精确类型。"""

import importlib.util
import json
import sqlite3
import tempfile
import unittest
from pathlib import Path


SOURCE = Path(__file__).with_name("verify-three-line-structure-api-parity.py")
SPEC = importlib.util.spec_from_file_location("three_line_structure", SOURCE)
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class ThreeLineTypeMappingTest(unittest.TestCase):
    def setUp(self):
        self.mapping = {
            "id": "jaxrs-response-namespace",
            "types": {
                "1.0.x": "javax.ws.rs.core.Response",
                "2.0.x": "jakarta.ws.rs.core.Response",
                "3.0.x": "jakarta.ws.rs.core.Response",
            },
            "reason": "JAX-RS 命名空间适配",
            "evidence": "ddd4j-web/ddd4j-web-quarkus/src/test/java/ExampleTest.java",
        }

    def test_type_mapping_requires_actual_evidence_in_each_line(self):
        mapping = dict(self.mapping)
        old_path = mapping.pop("evidence")
        moved_path = "ddd4j-runtime/ddd4j-runtime-quarkus/src/test/java/ExampleTest.java"
        mapping["evidence"] = {
            "1.0.x": old_path,
            "2.0.x": moved_path,
            "3.0.x": old_path,
        }
        with tempfile.TemporaryDirectory() as directory:
            roots = [Path(directory) / str(number) for number in (1, 2, 3)]
            for root, evidence in zip(roots, mapping["evidence"].values()):
                path = root / evidence
                path.parent.mkdir(parents=True)
                path.touch()
            MODULE.validate_type_mappings([mapping], roots)

            incomplete = dict(mapping, evidence={"1.0.x": old_path, "3.0.x": old_path})
            with self.assertRaisesRegex(ValueError, "expected one path per line"):
                MODULE.validate_type_mappings([incomplete], roots)
            traversal = dict(mapping, evidence={
                **mapping["evidence"], "2.0.x": "../" + moved_path,
            })
            with self.assertRaisesRegex(ValueError, "invalid type mapping evidence path"):
                MODULE.validate_type_mappings([traversal], roots)

            (roots[1] / moved_path).unlink()
            with self.assertRaisesRegex(ValueError, "type mapping evidence missing .* in 2.0.x"):
                MODULE.validate_type_mappings([mapping], roots)

    def test_identical_raw_members_survive_line_specific_type_mappings(self):
        prefix = "sample|example/Reply|getPayload|"
        suffix = "|generic=|throws=|constant=|params="
        raw = prefix + "()Ljavax/ws/rs/core/Response;" + suffix
        old = {raw}
        sets, bridges = MODULE.normalize_api_entries([old, old, old], [old, old, old], [self.mapping])
        self.assertEqual([old, old, old], sets)
        self.assertEqual(sets, bridges)

        renamed = raw.replace("javax/ws", "jakarta/ws")
        sets, _ = MODULE.normalize_api_entries([old, {renamed}, {renamed}], [set()] * 3, [self.mapping])
        self.assertEqual(sets[0], sets[1])
        self.assertEqual(sets[1], sets[2])
        for changed in [raw.replace("params=", "params=id"), raw.replace("constant=", "constant=String changed"),
                        raw.replace("generic=", "generic=()TT;"), raw.replace("throws=", "throws=Ljava/io/IOException;"),
                        raw.replace("getPayload", "getBody")]:
            with self.subTest(changed=changed):
                sets, _ = MODULE.normalize_api_entries([old, old, {changed}], [set()] * 3, [self.mapping])
                self.assertNotEqual(sets[1], sets[2])
        sets, _ = MODULE.normalize_api_entries([old, old, {raw, renamed}], [set()] * 3, [self.mapping])
        self.assertEqual(1, len(sets[2] - sets[1]))

    def test_unapproved_namespace_change_remains_visible(self):
        old = "(Ljavax/ws/rs/core/Response;)Ljavax/ws/rs/core/Response;"
        new = "(Ljakarta/ws/rs/core/Response;)Ljakarta/ws/rs/core/Response;"
        self.assertNotEqual(MODULE.normalize_descriptor(old, [], "1.0.x"),
                            MODULE.normalize_descriptor(new, [], "2.0.x"))

    def test_servlet_exception_mapping_is_limited_to_the_approved_filter(self):
        owner = ("ddd4j-samples/ddd4j-sample-spring-satoken|"
                 "io/ddd4j/sample/spring/satoken/adapter/web/auth/SaTokenContextFilter")
        mapping = {
            "id": "sample-servlet-exception", "member": owner + "|doFilter",
            "types": {"1.0.x": "javax.servlet.ServletException", "2.0.x": "jakarta.servlet.ServletException",
                      "3.0.x": "jakarta.servlet.ServletException"},
            "reason": "Servlet API", "evidence": "SpringSatokenHttpTest.java",
        }
        def entries(method):
            return [{owner + "|" + method + "|()V|generic=|throws=L" + namespace
                     + "/servlet/ServletException;|constant=|params="}
                    for namespace in ("javax", "jakarta", "jakarta")]

        bridges = [set(), set(), set()]
        allowed, _ = MODULE.normalize_api_entries(entries("doFilter"), bridges, [mapping])
        self.assertEqual(allowed[0], allowed[1])
        self.assertEqual(allowed[1], allowed[2])
        others, _ = MODULE.normalize_api_entries(entries("otherMethod"), bridges, [mapping])
        self.assertNotEqual(others[0], others[1])

    def test_approved_mapping_matches_only_the_exact_type(self):
        old = "(Ljavax/ws/rs/core/Response;Ljavax/ws/rs/core/HttpHeaders;)V"
        new = "(Ljakarta/ws/rs/core/Response;Ljakarta/ws/rs/core/HttpHeaders;)V"
        mappings = [self.mapping]
        normalized_old = MODULE.normalize_descriptor(old, mappings, "1.0.x")
        normalized_new = MODULE.normalize_descriptor(new, mappings, "2.0.x")
        self.assertNotEqual(normalized_old, normalized_new)
        self.assertIn("Ljavax/ws/rs/core/HttpHeaders;", normalized_old)
        self.assertIn("Ljakarta/ws/rs/core/HttpHeaders;", normalized_new)
        self.assertEqual(
            MODULE.normalize_descriptor("(Ljavax/ws/rs/core/Response;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/ws/rs/core/Response;)V", mappings, "2.0.x"),
        )

    def test_prefix_or_incomplete_mapping_is_rejected(self):
        invalid = dict(self.mapping)
        invalid["types"] = dict(self.mapping["types"], **{"1.0.x": "javax.ws.rs.*"})
        with self.assertRaises(ValueError):
            MODULE.normalize_descriptor("(Ljavax/ws/rs/core/Response;)V", [invalid], "1.0.x")

    def test_repository_policy_maps_only_reviewed_exact_types(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        old = MODULE.normalize_descriptor("()Ljavax/ws/rs/core/Response;", mappings, "1.0.x")
        new = MODULE.normalize_descriptor("()Ljakarta/ws/rs/core/Response;", mappings, "2.0.x")
        self.assertEqual(old, new)
        self.assertNotEqual(
            MODULE.normalize_descriptor("()Ljavax/ws/rs/core/HttpHeaders;", mappings, "1.0.x"),
            MODULE.normalize_descriptor("()Ljakarta/ws/rs/core/HttpHeaders;", mappings, "2.0.x"),
        )
        self.assertEqual(
            MODULE.normalize_descriptor("(Lcom/fasterxml/jackson/databind/ObjectMapper;)V", mappings, "2.0.x"),
            MODULE.normalize_descriptor("(Ltools/jackson/databind/ObjectMapper;)V", mappings, "3.0.x"),
        )
        self.assertEqual(
            MODULE.normalize_descriptor("()Lcom/fasterxml/jackson/databind/JsonNode;", mappings, "2.0.x"),
            MODULE.normalize_descriptor("()Ltools/jackson/databind/JsonNode;", mappings, "3.0.x"),
        )
        self.assertNotEqual(
            MODULE.normalize_descriptor("()Lcom/fasterxml/jackson/databind/node/ObjectNode;", mappings, "2.0.x"),
            MODULE.normalize_descriptor("()Ltools/jackson/databind/node/ObjectNode;", mappings, "3.0.x"),
        )
        for old_type, new_type in (
            ("com/fasterxml/jackson/databind/JavaType", "tools/jackson/databind/JavaType"),
            ("com/fasterxml/jackson/core/type/TypeReference", "tools/jackson/core/type/TypeReference"),
            ("com/fasterxml/jackson/core/JacksonException", "tools/jackson/core/JacksonException"),
            ("com/fasterxml/jackson/databind/exc/InvalidFormatException",
             "tools/jackson/databind/exc/InvalidFormatException"),
        ):
            self.assertEqual(
                MODULE.normalize_descriptor(f"(L{old_type};)V", mappings, "2.0.x"),
                MODULE.normalize_descriptor(f"(L{new_type};)V", mappings, "3.0.x"),
            )
        self.assertEqual(
            MODULE.normalize_descriptor(
                "Lcom/fasterxml/jackson/core/type/TypeReference<Ljava/lang/String;>;", mappings, "2.0.x"),
            MODULE.normalize_descriptor(
                "Ltools/jackson/core/type/TypeReference<Ljava/lang/String;>;", mappings, "3.0.x"),
        )
        self.assertNotEqual(
            MODULE.normalize_descriptor("Lcom/fasterxml/jackson/core/type/TypeReferenceExtra;", mappings, "2.0.x"),
            MODULE.normalize_descriptor("Ltools/jackson/core/type/TypeReferenceExtra;", mappings, "3.0.x"),
        )
        for java_type in ("Payload", "ConstraintValidator", "ConstraintValidatorContext"):
            self.assertEqual(
                MODULE.normalize_descriptor(f"(Ljavax/validation/{java_type};)V", mappings, "1.0.x"),
                MODULE.normalize_descriptor(f"(Ljakarta/validation/{java_type};)V", mappings, "2.0.x"),
            )
        self.assertNotEqual(
            MODULE.normalize_descriptor("(Ljavax/validation/ConstraintViolation;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/validation/ConstraintViolation;)V", mappings, "2.0.x"),
        )

    def test_servlet_namespace_mapping_is_exact(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        for servlet_type in ("HttpServletRequest", "HttpServletResponse", "Cookie"):
            old = f"(Ljavax/servlet/http/{servlet_type};)V"
            new = f"(Ljakarta/servlet/http/{servlet_type};)V"
            self.assertEqual(MODULE.normalize_descriptor(old, mappings, "1.0.x"),
                             MODULE.normalize_descriptor(new, mappings, "2.0.x"))
            self.assertEqual(MODULE.normalize_descriptor(new, mappings, "2.0.x"),
                             MODULE.normalize_descriptor(new, mappings, "3.0.x"))
        self.assertNotEqual(
            MODULE.normalize_descriptor("(Ljavax/servlet/http/HttpSession;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/servlet/http/HttpSession;)V", mappings, "2.0.x"),
        )

    def test_persistence_and_cdi_namespace_mappings_are_exact(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        for old_type, new_type in (
            ("javax/persistence/EntityManager", "jakarta/persistence/EntityManager"),
            ("javax/persistence/EntityManagerFactory", "jakarta/persistence/EntityManagerFactory"),
            ("javax/enterprise/inject/Instance", "jakarta/enterprise/inject/Instance"),
        ):
            self.assertEqual(
                MODULE.normalize_descriptor(f"(L{old_type};)V", mappings, "1.0.x"),
                MODULE.normalize_descriptor(f"(L{new_type};)V", mappings, "2.0.x"),
            )
        for old_type, new_type in (
            ("javax/persistence/TypedQuery", "jakarta/persistence/TypedQuery"),
            ("javax/enterprise/inject/InstanceHandle", "jakarta/enterprise/inject/InstanceHandle"),
        ):
            self.assertNotEqual(
                MODULE.normalize_descriptor(f"(L{old_type};)V", mappings, "1.0.x"),
                MODULE.normalize_descriptor(f"(L{new_type};)V", mappings, "2.0.x"),
            )

    def test_panache_typed_query_only_matches_the_registered_member(self):
        mappings = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())["typeMappings"]
        name = ("ddd4j-data/ddd4j-data-event-store-panache|"
                "io/ddd4j/data/event/store/panache/query/StoredEventQuery|bind")
        legacy = (name + "|(Ljavax/persistence/TypedQuery;)Ljavax/persistence/TypedQuery;"
                  "|generic=<T:Ljava/lang/Object;>(Ljavax/persistence/TypedQuery<TT;>;)"
                  "Ljavax/persistence/TypedQuery<TT;>;|throws=|constant=|params=query")
        modern = legacy.replace("javax/", "jakarta/")

        def compare(left, right):
            apis, _ = MODULE.normalize_api_entries([{left}, {right}, {right}], [set()] * 3, mappings)
            return apis[0] == apis[1] == apis[2]

        self.assertTrue(compare(legacy, modern))
        for original, changed in (("|bind|", "|unbind|"), ("/StoredEventQuery|", "/OtherQuery|"),
                                  ("event-store-panache|", "event-store-jpa|")):
            self.assertFalse(compare(legacy.replace(original, changed), modern.replace(original, changed)))
        self.assertFalse(compare(legacy, modern.replace("params=query", "params=other")))
        self.assertFalse(compare(legacy, modern.replace("<TT;>", "<Ljava/lang/String;>")))
        self.assertFalse(compare(legacy, modern.replace(";)Ljakarta/persistence/TypedQuery;", ";)V")))

    def test_jdk8_jpa_repository_jakarta_entity_manager_alias_is_exact(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        self.assertEqual(
            MODULE.normalize_descriptor("(Ljakarta/persistence/EntityManager;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/persistence/EntityManager;)V", mappings, "2.0.x"),
        )
        self.assertNotEqual(
            MODULE.normalize_descriptor("(Ljakarta/persistence/EntityManagerFactory;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/persistence/EntityManager;)V", mappings, "2.0.x"),
        )

    def test_helidon_cdi_bean_manager_namespace_is_exact(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        self.assertEqual(
            MODULE.normalize_descriptor("(Ljavax/enterprise/inject/spi/BeanManager;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/enterprise/inject/spi/BeanManager;)V", mappings, "2.0.x"),
        )
        self.assertNotEqual(
            MODULE.normalize_descriptor("(Ljavax/enterprise/inject/spi/Bean;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/enterprise/inject/spi/Bean;)V", mappings, "2.0.x"),
        )

    def test_jms_namespace_mapping_is_exact(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        for jms_type in ("Session", "Message", "Destination", "JMSException"):
            old = f"(Ljavax/jms/{jms_type};)Ljavax/jms/{jms_type};"
            new = f"(Ljakarta/jms/{jms_type};)Ljakarta/jms/{jms_type};"
            self.assertEqual(MODULE.normalize_descriptor(old, mappings, "1.0.x"),
                             MODULE.normalize_descriptor(new, mappings, "2.0.x"))
            self.assertEqual(MODULE.normalize_descriptor(new, mappings, "2.0.x"),
                             MODULE.normalize_descriptor(new, mappings, "3.0.x"))
        self.assertNotEqual(
            MODULE.normalize_descriptor("(Ljavax/jms/Connection;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/jms/Connection;)V", mappings, "2.0.x"),
        )

    def test_jaxrs_container_context_mapping_is_exact(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        for context_type in ("ContainerRequestContext", "ContainerResponseContext"):
            old = f"(Ljavax/ws/rs/container/{context_type};)V"
            new = f"(Ljakarta/ws/rs/container/{context_type};)V"
            self.assertEqual(MODULE.normalize_descriptor(old, mappings, "1.0.x"),
                             MODULE.normalize_descriptor(new, mappings, "2.0.x"))
        self.assertNotEqual(
            MODULE.normalize_descriptor("(Ljavax/ws/rs/container/ResourceInfo;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/ws/rs/container/ResourceInfo;)V", mappings, "2.0.x"),
        )

    def test_dropwizard_core_package_mapping_is_exact(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        for old_type, new_type in (
            ("io/dropwizard/Application", "io/dropwizard/core/Application"),
            ("io/dropwizard/Configuration", "io/dropwizard/core/Configuration"),
            ("io/dropwizard/ConfiguredBundle", "io/dropwizard/core/ConfiguredBundle"),
            ("io/dropwizard/setup/Bootstrap", "io/dropwizard/core/setup/Bootstrap"),
            ("io/dropwizard/setup/Environment", "io/dropwizard/core/setup/Environment"),
        ):
            self.assertEqual(
                MODULE.normalize_descriptor(f"(L{old_type};)L{old_type};", mappings, "1.0.x"),
                MODULE.normalize_descriptor(f"(L{new_type};)L{new_type};", mappings, "2.0.x"),
            )
        self.assertNotEqual(
            MODULE.normalize_descriptor("(Lio/dropwizard/setup/Command;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Lio/dropwizard/core/setup/Command;)V", mappings, "2.0.x"),
        )

    def test_jaxrs_exception_mapper_mapping_is_exact(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        self.assertEqual(
            MODULE.normalize_descriptor("Ljavax/ws/rs/ext/ExceptionMapper<Ljava/lang/Throwable;>;", mappings, "1.0.x"),
            MODULE.normalize_descriptor("Ljakarta/ws/rs/ext/ExceptionMapper<Ljava/lang/Throwable;>;", mappings, "2.0.x"),
        )
        self.assertNotEqual(
            MODULE.normalize_descriptor("Ljavax/ws/rs/ext/MessageBodyReader<Ljava/lang/String;>;", mappings, "1.0.x"),
            MODULE.normalize_descriptor("Ljakarta/ws/rs/ext/MessageBodyReader<Ljava/lang/String;>;", mappings, "2.0.x"),
        )

    def test_validation_exception_mapping_is_exact(self):
        policy = json.loads((SOURCE.parents[1] / "config/parity/three-line-policy.json").read_text())
        mappings = policy["typeMappings"]
        for exception in (
            "ValidationException", "ConstraintViolationException", "ConstraintDeclarationException",
            "ConstraintDefinitionException", "GroupDefinitionException", "UnexpectedTypeException",
        ):
            self.assertEqual(
                MODULE.normalize_descriptor(f"(Ljavax/validation/{exception};)V", mappings, "1.0.x"),
                MODULE.normalize_descriptor(f"(Ljakarta/validation/{exception};)V", mappings, "2.0.x"),
            )
        self.assertNotEqual(
            MODULE.normalize_descriptor("(Ljavax/validation/ConstraintViolation;)V", mappings, "1.0.x"),
            MODULE.normalize_descriptor("(Ljakarta/validation/ConstraintViolation;)V", mappings, "2.0.x"),
        )

    def test_mapping_evidence_must_exist_in_all_three_roots(self):
        with tempfile.TemporaryDirectory() as directory:
            roots = [Path(directory) / str(index) for index in range(3)]
            for root in roots:
                root.mkdir()
            with self.assertRaises(ValueError):
                MODULE.validate_type_mappings([self.mapping], roots)

    def test_mapping_evidence_can_move_between_release_lines(self):
        evidence = {
            "1.0.x": "legacy/src/test/java/ProviderTest.java",
            "2.0.x": "extensions/src/test/java/ProviderTest.java",
            "3.0.x": "legacy/src/test/java/ProviderTest.java",
        }
        mapping = dict(self.mapping, evidence=evidence)
        with tempfile.TemporaryDirectory() as directory:
            roots = [Path(directory) / line for line in evidence]
            for root, relative_path in zip(roots, evidence.values()):
                test = root / relative_path
                test.parent.mkdir(parents=True)
                test.write_text("test")
            MODULE.validate_type_mappings([mapping], roots)

            (roots[1] / evidence["2.0.x"]).unlink()
            for root in roots[::2]:
                test = root / evidence["2.0.x"]
                test.parent.mkdir(parents=True)
                test.write_text("test")
            with self.assertRaisesRegex(ValueError, r"missing.*2\.0\.x"):
                MODULE.validate_type_mappings([mapping], roots)

    def test_line_specific_mapping_evidence_rejects_invalid_entries(self):
        evidence = dict.fromkeys(("1.0.x", "2.0.x", "3.0.x"), self.mapping["evidence"])
        invalid = (
            {line: path for line, path in evidence.items() if line != "2.0.x"},
            dict(evidence, unknown=self.mapping["evidence"]),
            dict(evidence, **{"2.0.x": ""}),
            dict(evidence, **{"2.0.x": 17}),
            dict(evidence, **{"2.0.x": "/tmp/ProviderTest.java"}),
            dict(evidence, **{"2.0.x": "../ProviderTest.java"}),
        )
        with tempfile.TemporaryDirectory() as directory:
            roots = [Path(directory) / line for line in evidence]
            for root in roots:
                test = root / self.mapping["evidence"]
                test.parent.mkdir(parents=True)
                test.write_text("test")
            for entry in invalid:
                with self.subTest(evidence=entry):
                    with self.assertRaisesRegex(ValueError, r"invalid type mapping evidence"):
                        MODULE.validate_type_mappings([dict(self.mapping, evidence=entry)], roots)

    def test_own_api_and_duplicate_ids_cannot_be_mapped(self):
        with tempfile.TemporaryDirectory() as directory:
            roots = [Path(directory) / str(index) for index in range(3)]
            for root in roots:
                evidence = root / self.mapping["evidence"]
                evidence.parent.mkdir(parents=True)
                evidence.write_text("test")
            own = dict(self.mapping)
            own["types"] = {line: "io.ddd4j.core.Foo" for line in self.mapping["types"]}
            with self.assertRaises(ValueError):
                MODULE.validate_type_mappings([own], roots)
            with self.assertRaises(ValueError):
                MODULE.validate_type_mappings([self.mapping, self.mapping], roots)

    def test_codegraph_diagnostics_do_not_hide_unapproved_namespace(self):
        source = "ddd4j-core/src/main/java/example/Handler.java"
        with tempfile.TemporaryDirectory() as directory:
            signatures = []
            for index, namespace in enumerate(("javax", "jakarta")):
                root = Path(directory) / str(index)
                database = root / ".codegraph/codegraph.db"
                database.parent.mkdir(parents=True)
                with sqlite3.connect(database) as connection:
                    connection.execute("CREATE TABLE nodes (file_path TEXT, qualified_name TEXT, "
                                       "name TEXT, signature TEXT, return_type TEXT, visibility TEXT, kind TEXT)")
                    connection.execute("INSERT INTO nodes VALUES (?, ?, ?, ?, ?, ?, ?)",
                                       (source, "example.Handler.handle", "handle",
                                        f"handle({namespace}.ws.rs.core.Response response)",
                                        "void", "public", "method"))
                signatures.append(MODULE.codegraph_signatures(root, {source}))
            self.assertNotEqual(signatures[0], signatures[1])


if __name__ == "__main__":
    unittest.main()
