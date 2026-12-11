# ddd4j-data-event-store-esdb

## 从聚合修订号到可恢复的集成事件

[EsdbEventStore.toExpectedRevision](src/main/java/io/ddd4j/data/event/store/esdb/EsdbEventStore.java) 把核心调用者掌握的聚合版本映射到 EventStoreDB 的原生追加条件。[EsdbEventStore.read](src/main/java/io/ddd4j/data/event/store/esdb/EsdbEventStore.java) 按聚合版本范围翻页，[EsdbEventStore.readAll](src/main/java/io/ddd4j/data/event/store/esdb/EsdbEventStore.java) 则在全局日志中过滤系统流和其他前缀，跳过页边界重复的游标，直到取够业务记录或读到日志末尾。这里一个原生读取页可能交不出一个完整业务批次。

[IntegrationEventRelay.relayOnce](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-event-store-esdb/src/main/java/io/ddd4j/data/event/store/esdb/IntegrationEventRelay.java) 从 [RelayCheckpointStore](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-event-store-esdb/src/main/java/io/ddd4j/data/event/store/esdb/RelayCheckpointStore.java) 读取下一个位置，映射每个领域事件。有映射则发布，成功后保存 `position + 1`，无映射也推进。发布抛错会中断当前记录的推进。发布成功到保存位置之间仍是两个操作，接收方应能处理该记录再次交付。

```mermaid
flowchart LR
  A["从已保存位置 readAll"] --> B{"该领域事件有集成映射吗"}
  B -->|有| C["发布集成事件"]
  C -->|成功| D["保存 position + 1"]
  C -->|失败| E["本条位置未推进"]
  B -->|无| D
```

## 按改动定位源码

| 源码入口 | 维护时关注的行为 |
|---|---|
| [EsdbEventStore](src/main/java/io/ddd4j/data/event/store/esdb/EsdbEventStore.java) | 追加冲突从流标识和期望修订号追到 EventStoreDB 的原生参数。核对首次追加和已有流追加两个分支。 |
| [IntegrationEventRelay](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-event-store-esdb/src/main/java/io/ddd4j/data/event/store/esdb/IntegrationEventRelay.java) | 从读取记录追到发布和检查点更新。发布失败时，观察下次从哪个位置恢复。 |
| [RelayCheckpointStore](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-event-store-esdb/src/main/java/io/ddd4j/data/event/store/esdb/RelayCheckpointStore.java) | 检查点的读写独立于事件追加。调试重放时记录最后成功的位置和下一批第一条记录。 |

## 排查顺序

排查漏投或重投时同时记录事件流修订号与 relay 的消费位置，两者含义不同。

## 已有行为用例

| 要核对的行为 | 对应用例 |
|---|---|
| 查询能读取首批以后的结果 | [EsdbEventStoreIT](src/test/java/io/ddd4j/data/event/store/esdb/EsdbEventStoreIT.java) · `readsPastTheFirstBatch` |
| 期望修订号与核心当前版本契约一致 | [EsdbEventStoreTest](src/test/java/io/ddd4j/data/event/store/esdb/EsdbEventStoreTest.java) · `expectedRevisionShouldFollowCoreCurrentVersionContract` |

## 回归

优先运行 [EsdbEventStoreIT](src/test/java/io/ddd4j/data/event/store/esdb/EsdbEventStoreIT.java)、[EsdbEventStoreTest](src/test/java/io/ddd4j/data/event/store/esdb/EsdbEventStoreTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-event-store-esdb -am -Dtest=EsdbEventStoreIT,EsdbEventStoreTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-event-store-esdb -am verify
```

所列集成用例使用 Testcontainers。核对测试报告中对应测试类的执行数和跳过数。只运行单元用例时，单独记录仍缺的数据库或 broker 往返。
