"""要求 CI 实际执行五种事件与消息存储的共表、锁、事务、检查点及租约用例。"""
from pathlib import Path
import xml.etree.ElementTree as ET

DATA = Path(__file__).resolve().parents[1] / "ddd4j-data"
REQUIRED = {
    "event.store.jpa.StoredEventEntityMappingTest": {
        "eventRepositoriesUseJpaBusinessFoundations",
        "mapsSharedEventStoreIdentityAndPositionConstraint",
    },
    "event.store.jpa.JpaEventStoreTest": {
        "inheritedCrudReadsTenantKeyButCannotRewriteEventHistory",
        "sameAggregateAcrossTenantsHasIndependentVersionsAndGlobalPositions",
        "customRepositoryMustControlAllReadPaths",
        "customRepositoryMustControlVersionConflict",
        "customRepositoryMustControlPositionAndPersistence",
    },
    "event.store.mybatis.MybatisEventStoreTest": {
        "tenantStreamsAreIndependentWithGlobalPositions",
        "readBackAggregateIdsUseValueEquality",
    },
    "event.store.mybatis.MybatisEventStoreMysqlIT": {"mysqlTenantKeysRemainCaseSensitive"},
    "event.store.mybatis.ProjectionPositionMybatisIT": {
        "saveIncrReload_完整循环_应跨仓储实例读回最终位置",
        "resetToZero_流不存在_应插入零位行",
    },
    "event.store.mybatisplus.MybatisPlusEventStoreTest": {
        "tenantStreamsAreIndependentWithGlobalPositions", "rollbackAndCommitWithTheBusinessMapper",
    },
    "event.store.panache.ProjectionRepositoryCdiContractTest": {"repositoryIsApplicationScoped"},
    "event.store.panache.PanacheEventStoreTest": {"tenantStreamsAreIndependentWithGlobalPositions"},
    "event.store.panache.PanacheManagedEventStoreTest": {
        "independentAppendSurvivesRollbackOfSuspendedTransaction",
    },
    "event.store.panache.JpaManagedParticipationIT": {
        "managedParticipationShouldCommitAllRowsAndKeepBusinessEntityManaged",
        "managedParticipationShouldFollowOuterRollback",
        "caughtOperationFailureShouldStillRollBackOuterTransaction",
        "markerFailureShouldKeepOriginalFailureAndFrameworkShouldAbort",
    },
    "event.store.panache.SharedEventTableTest": {"fiveAdaptersContinueOneStreamWithoutCrossingTenants"},
    "event.store.r2dbc.R2dbcAsyncEventStoreTest": {"tenantIsBoundAtSubscriptionAndPositionIsGlobal"},
    "event.store.r2dbc.R2dbcEventStorePostgresIT": {
        "appendAndReadShouldRoundTripTypedMetadataOnPostgres",
    },
    "event.store.jpa.JpaManagedParticipationTest": {
        "customRepositoryLocksOnceBeforeAllocatingPositionsForTheBatch",
        "managedOperationsMustNotUseResourceLocalOrEntityManagerLifecycleMethods",
    },
    "event.store.jpa.JpaEventStorePostgresIT": {
        "concurrentAppendsMustSerializeGlobalPositionAllocation",
        "realOutboxAndEventAppendShareCallerRollbackAndRetry",
        "participatingFailureShouldMakeCaughtTransactionUncommittableWithoutPartialWrites",
    },
    "event.store.jpa.EntityManagerProjectionPositionRepositoryTest": {
        "commitsSnapshotsAndResetAcrossFactoryRestart",
        "failureAfterFlushedCheckpointRollsBackDurably",
        "requiresCallerTransactionWithoutStartingOrClosingOne",
        "incrementRefreshesTargetWithoutDetachingOtherPendingEntities",
    },
    "event.store.jpa.JpaProjectionCommitterTest": {
        "firstCommitMustInsertCheckpointAndViewInSameTransaction",
        "viewFailureMustRollbackCheckpointAndView",
        "staleExpectedPositionMustNotRunViewWork",
        "advanceAfterViewWorkMustRollbackViewSideEffects",
    },
    "event.store.jpa.JpaProjectionCommitterPostgresIT": {
        "firstCommitInsertsPostgresViewAndCheckpointTogether",
        "postgresViewFailureRollsBackBothChanges",
        "stalePostgresPositionSkipsViewWork",
        "postgresPositionAdvanceDuringViewWorkRollsBackView",
    },
    "event.store.r2dbc.ProjectionPositionR2dbcIT": {
        "restartsAtLastCommittedCheckpointWhenDatabaseRejectsAdvance",
    },
    "event.store.r2dbc.R2dbcProjectionCommitterPostgresIT": {
        "postgresCommitUpdatesViewAndCheckpointTogether", "postgresStalePositionSkipsViewWork",
        "postgresViewFailureRollsBackBothChanges", "postgresConcurrentAdvanceRollsBackViewWork",
    },
    "mq.store.jpa.JpaMQDeliveryStoreTest": {
        "outboxAppendMustJoinAndRollbackCallerTransaction", "inboxMustDeduplicatePerConsumerAndRollbackFirstRecord",
        "claimAndOwnershipMustSurviveExpiryWhileRejectingStaleOwner",
        "exhaustedRecordMustBecomeDeadAndExplicitReplayMustResetDelivery",
    },
    "mq.store.jpa.JpaMQDeliveryStorePostgresIT": {
        "postgresInboxAllowsOnlyOneConcurrentFirstRecord", "twoWorkersCanOnlyClaimOnePostgresRecord",
        "expiredLeaseRejectsPreviousOwnerOnPostgres",
    },
    "mq.store.jpa.JpaMQStoreMysqlIT": {"jpaReadsAndWritesTheSameSchemaAsJdbc"},
    "mq.store.mybatis.MybatisMQStoreTest": {
        "paymentOutboxAndInboxShareCallerCommitAndRollback", "concurrentDuplicateKeepsTheConsumerTransactionUsable",
        "corruptHeadersRollBackEveryClaimInTheBatch", "tenantIsAuditedAndDoesNotChangeGlobalIdentityOrInboxDeduplication",
        "onlyCurrentOwnerCanCompleteTheLeaseAndFutureMessagesWait", "retryDeadLetterAndReplayUseCoreDispatcherPolicy",
    },
    "event.store.r2dbc.StorageRepositoryContractTest": {
        "resolvesTheRowAndQueryWithoutRegisteringAnInstance",
        "copiesStreamIdentityWithoutAnOpenConnection",
        "rejectsHistoryRewritesOnSubscription",
    },
    "mq.store.mybatisplus.MybatisPlusMQStoreTest": {
        "bothMapperRepositoriesPreserveProtocolAndTransactionScope",
        "mapperOwnsPaymentAndMessageTransaction", "expiredLeaseCannotOverwriteNewOwner",
    },
    "mq.store.panache.PanacheMQStoreTest": {
        "messageRepositoriesDoNotExposeBusinessMutations",
        "requiresBusinessTransactionAndRollsBackBothWrites", "expiredLeaseCannotOverwriteNewOwnerAfterOuterRollback",
    },
    "mq.store.r2dbc.R2dbcMQDeliveryStorePostgresIT": {
        "postgresCompetingClaimHasOnlyOneOwner", "postgresExpiredLeaseAndDeadReplayRecover",
        "postgresInboxDeduplicatesPerConsumer", "postgresWriterAndInboxRollbackWithCallerTransaction",
    },
    "mq.store.r2dbc.R2dbcMQDeliveryStoreTest": {
        "writerAndInboxJoinCallerTransactionAndRollbackTogether", "expiredLeaseCanBeTakenOverButPreviousOwnerCannotReschedule",
        "deadLetterCanBeReplayedAndClaimedAgain", "duplicateInboxMessageDoesNotRunConsumerAgain",
    },
}

# 同一组契约必须在真实数据库通过，避免 H2 掩盖保存点和租约竞争的方言差异。
for database in ("Mysql", "Postgres"):
    REQUIRED[f"mq.store.mybatis.MybatisMQStore{database}IT"] = REQUIRED["mq.store.mybatis.MybatisMQStoreTest"] | {
        "competingDispatchersClaimTheMessageOnce",
    }


def verify(data):
    for suffix, required in REQUIRED.items():
        family, _, framework, _ = suffix.split(".")
        directory = data / f"ddd4j-data-{family}-store-{framework}/target/surefire-reports"
        name = "io.ddd4j.data." + suffix
        report = directory / f"TEST-{name}.xml"
        if not report.is_file():
            raise SystemExit(f"缺少存储测试报告 {report}")
        suite = ET.parse(report).getroot()
        cases = suite.findall("testcase")
        if (suite.tag != "testsuite" or suite.get("name") != name
                or int(suite.attrib["tests"]) != len(cases)
                or any(int(suite.attrib[key]) for key in ("skipped", "errors", "failures"))):
            raise SystemExit(f"{name} 报告不完整，或存在跳过、错误、失败")
        passed = {case.get("name") for case in cases if case.get("classname") == name
                  and not any(case.find(tag) is not None for tag in ("skipped", "failure", "error"))}
        if required - passed:
            raise SystemExit(f"{name} 未通过指定用例 {sorted(required - passed)}")


if __name__ == "__main__":
    verify(DATA)
    print(f"已验证 {sum(map(len, REQUIRED.values()))} 个用例，覆盖五套事件存储、投影与五套消息存储")
