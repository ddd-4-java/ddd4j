"""要求 CI 实际执行五种事件存储的共表用例和 JPA 仓储、锁、事务、检查点用例。"""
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
    "event.store.mybatisplus.MybatisPlusEventStoreTest": {"tenantStreamsAreIndependentWithGlobalPositions"},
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
}


def verify(data):
    for suffix, required in REQUIRED.items():
        framework = suffix.split(".")[-2]
        directory = data / f"ddd4j-data-event-store-{framework}/target/surefire-reports"
        name = "io.ddd4j.data." + suffix
        report = directory / f"TEST-{name}.xml"
        if not report.is_file():
            raise SystemExit(f"缺少事件仓储测试报告 {report}")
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
    print(f"已验证 {sum(map(len, REQUIRED.values()))} 个用例，覆盖五种事件存储、JPA 仓储及事务")
