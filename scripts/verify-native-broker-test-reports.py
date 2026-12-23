#!/usr/bin/env python3
"""Require executed, non-skipped native Broker Testcontainers reports."""

import argparse
import runpy
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


REQUIRED = {
    "ddd4j-mq-kafka": "KafkaMQClientRoundTripTest",
    "ddd4j-mq-rabbitmq": "RabbitMQContainerIntegrationTest",
    "ddd4j-mq-nats": "NatsJetStreamIntegrationTest",
    "ddd4j-mq-mqtt": "MqttContainerIntegrationTest",
    "ddd4j-mq-mqtt-mica": "MicaMqttContainerIntegrationTest",
    "ddd4j-mq-activemq": "ArtemisContainerIntegrationTest",
    "ddd4j-mq-pulsar": "PulsarContainerIntegrationTest",
    "ddd4j-mq-tdmq": "TdmqPulsarProtocolIntegrationTest",
    "ddd4j-mq-rocketmq": "RocketMQNativeIntegrationTest",
    "ddd4j-mq-redis-stream": "RedisStreamNativeCausalityIT",
    "ddd4j-mq-sqs": "SqsBrokerIntegrationTest",
}


REQUIRED_METHODS = {
    "KafkaRetryOffsetTest": ["retryBlocksLaterRecordUntilBrokerCommit"],
    "KafkaMQClientRoundTripTest": [
        "produceConsumeRoundTrip"
    ],
    "RabbitMQContainerIntegrationTest": [
        "rabbitMQPropertiesConnectsToContainerBroker",
        "rabbitMQContainerExposesStandardAmqpPort",
        "clientShouldRoundTripCausalityThroughNativeAmqpHeaders",
        "producerMustReportClosedConnectionInsteadOfReturningSuccess",
        "failedListenerShouldBeNackedAndRedeliveredByTheBroker",
        "nativeAcknowledgmentShouldRequeueThenPermanentlyConfirm",
        "requiredListenerDeclarationFailureShouldRollBackOwnedChannels",
        "optionalListenerDeclarationFailureShouldKeepProducerAvailable",
        "closingDuringUnacknowledgedDeliveryShouldReleaseAndRequeue",
        "lostChannelRedeliversWithoutAcceptingStaleAcknowledgment",
        "competingAckAndRequeueProduceOneBrokerOutcome",
        "twoConsumersCompeteAfterRepeatedChannelLoss"
    ],
    "NatsJetStreamIntegrationTest": [
        "natsPropertiesConnectsAndJetStreamAcknowledgesPublish",
        "natsAdapterPublishesStableHeaderThroughJetStream",
        "natsAdapterConsumesJetStreamMessageAndKeepsInjectedConnectionOpen",
        "natsAdapterPrefersNativeCausalityHeadersOverPayloadMirror",
        "natsAdapterRedeliversAfterListenerFailureAndAcknowledgesSuccess",
        "natsAdapterRoutesTaggedAndUntaggedEventsThroughOneLogicalTopic"
    ],
    "MqttContainerIntegrationTest": [
        "publishesAndConsumesPayloadIdWithoutTakingOwnershipOfInjectedClient",
        "failedQosOneHandlerIsRedeliveredAfterPersistentSessionReconnect"
    ],
    "MicaMqttContainerIntegrationTest": [
        "publishesAndConsumesPayloadIdWithoutClosingInjectedClient"
    ],
    "ArtemisContainerIntegrationTest": [
        "nativeJmsCausalPropertiesShouldRoundTripThroughClient",
        "failedHandlerIsRedeliveredAndPublishedMessageKeepsItsId"
    ],
    "PulsarContainerIntegrationTest": [
        "taggedEventReachesSubscriberWithNativeCausalityProperties",
        "failedListenerIsRedeliveredByNativeBroker"
    ],
    "TdmqPulsarProtocolIntegrationTest": [
        "configuredBrokerDeliversBetweenIndependentClientsWithCausality",
        "failedConsumerIsRedeliveredWithStableBusinessId",
        "explicitNegativeAckSurvivesNormalListenerReturn",
        "exceptionThenNegativeAckKeepsIdentity"
    ],
    "RocketMQNativeIntegrationTest": [
        "namespacedTaggedMessageRoundTripsWithNativeHeaders",
        "failedListenerIsRedeliveredByNativeBroker"
    ],
    "RedisStreamNativeCausalityIT": [
        "nativeStreamFieldsCoverAbsentSingleAndBothCausalityIds",
        "nativeConsumerRestoresCausalityFromStreamFields",
        "failedDeliveryRemainsPendingUntilSuccessfulRetry",
        "configuredConsumerNameIsVisibleInNativeConsumerGroup",
        "anotherConsumerCanClaimIdlePendingDelivery"
    ],
    "SqsBrokerIntegrationTest": [
        "publishesConsumesAndDeletesMessageThroughSqsProtocol",
        "redeliversAfterListenerFailureAndDeletesAfterSuccess",
        "competingRequeuesRedeliverWithNewReceipt",
        "visibilityExpiryAllowsOneNewOwner"
    ]
}

read_suite = runpy.run_path(str(Path(__file__).with_name("verify-three-line-convergence.py")))["test_suite_results"]


def verify(root: Path) -> list[str]:
    """Return every missing, skipped or failed native Broker report."""
    problems = []
    for module, case in (*REQUIRED.items(), ("ddd4j-mq-kafka", "KafkaRetryOffsetTest")):
        directory = root / "ddd4j-mq" / module / "target" / "surefire-reports"
        reports = list(directory.glob(f"TEST-*{case}.xml"))
        if len(reports) != 1:
            problems.append(f"{module}: expected one {case} report, found {len(reports)}")
            continue
        try:
            package = module.removeprefix("ddd4j-mq-").replace("-", "")
            if reports[0].name != f"TEST-io.ddd4j.mq.{package}.{case}.xml":
                raise ValueError("unexpected native test class")
            suite = ET.parse(reports[0]).getroot()
            if suite.tag != "testsuite":
                raise ValueError("root element is not testsuite")
            if not {"tests", "skipped", "errors", "failures"} <= suite.attrib.keys():
                raise ValueError("missing native test counters")
            counts, passed = read_suite(reports[0])
            missing = set(REQUIRED_METHODS[case]) - passed
            if missing:
                raise ValueError("missing passed cases: " + ", ".join(sorted(missing)))
        except (ET.ParseError, OSError, KeyError, ValueError) as error:
            problems.append(f"{module}: invalid {case} report: {error}")
            continue
        if counts["tests"] <= 0 or any(counts[key] != 0 for key in
                                        ("skipped", "errors", "failures")):
            problems.append(f"{module}: {case} was not fully executed: {counts}")
        else:
            print(f"Executed {module}: {', '.join(sorted(passed))}")
            print(f"PASS: {module}/{case} ({counts['tests']} tests)")
    return problems


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path.cwd())
    arguments = parser.parse_args()
    problems = verify(arguments.root)
    for problem in problems:
        print(f"FAIL: {problem}", file=sys.stderr)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
