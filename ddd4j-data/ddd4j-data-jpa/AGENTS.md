# ddd4j-data-jpa

## 仓储交给领域层的对象

[JpaAggregateRepository.save](src/main/java/io/ddd4j/data/jpa/JpaAggregateRepository.java) 先把聚合映射为持久化对象，交给 `EntityManager.merge`，再把 **merge 返回的受管对象** 转回模型。因此持久化生成的值应沿返回路径带回调用者。查询条件也要经由仓储将领域属性转换成持久化属性。映射、条件和作用域属于适配器，聚合本身决定业务状态是否允许改变。

字段保护走另一条入口。[JpaEncryptFieldListener.prePersist](src/main/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListener.java) 和 `preUpdate` 在写入前处理标记字段，[JpaEncryptFieldListener.postLoad](src/main/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListener.java) 在加载后交给 [Ddd4jFieldCryptoHandler](../ddd4j-data-crypto/src/main/java/io/ddd4j/data/crypto/handler/Ddd4jFieldCryptoHandler.java)。默认装配找不到 `CryptoStrategy` 会跳过处理。排查库中值与模型不一致时，要把监听器是否启用和仓储映射分别查清。

聚合属性名和 JPA 持久化属性名可以不同。改条件翻译时分别以两种属性范围查询。改字段监听时用继承来的加密字段验证写入与恢复，并覆盖空值。两类问题要在各自的映射层解决。

## 按改动定位源码

| 源码入口 | 维护时关注的行为 |
|---|---|
| [JpaAggregateRepository](src/main/java/io/ddd4j/data/jpa/JpaAggregateRepository.java) | 聚合读取和保存从这里进入 JPA。修改实体映射后，应从新的持久化上下文重读主键和聚合字段。 |
| [TenantAwareId](src/main/java/io/ddd4j/data/jpa/TenantAwareId.java) | 检查同一业务标识属于不同租户时的标识构造、相等性和仓储查询条件。 |
| [JpaEncryptFieldListener](src/main/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListener.java) | 检查实体生命周期中加解密触发点，再核对数据库值与应用看到的字段值。 |

## 排查顺序

普通聚合仓储与事件流仓储各自维护持久化契约。处理租户主键或字段监听器的问题时，先用普通实体读写定位。

## 业务表审计与删除标记

继承 [TenantAwareEntityBase](src/main/java/io/ddd4j/data/jpa/entity/TenantAwareEntityBase.java) 的实体共用 `created_by`、`created_time`、`updated_by`、`updated_time`、`deleted` 五列。业务表迁移负责列类型、默认值和数据库的 `ON UPDATE` 规则。接入已有业务表时先核对五列是否齐全。

JPA 首次持久化时补齐毫秒精度的创建时间，已赋值的审计字段原样写入。新记录未赋值的更新时间为空，实体更新时由生命周期回调刷新。创建者和更新者由调用方写入，未提供时为 `0`。逻辑删除通过 `deleted` 保存 `0` 或 `1`，由具体业务仓储决定何时写标记、怎样过滤查询。

## 已有行为用例

| 要核对的行为 | 对应用例 |
|---|---|
| 仓储暴露实际使用的 EntityManager | [JpaAggregateRepositoryCrudTest](src/test/java/io/ddd4j/data/jpa/JpaAggregateRepositoryCrudTest.java) · `repository_shouldReturnEntityManager` |
| 持久化生命周期中继承字段的加解密 | [JpaEncryptFieldListenerContractTest](src/test/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListenerContractTest.java) · `lifecycleEncryptsAndDecryptsInheritedFieldOnly` |

## 回归

优先运行 [JpaAggregateRepositoryCrudTest](src/test/java/io/ddd4j/data/jpa/JpaAggregateRepositoryCrudTest.java)、[JpaEncryptFieldListenerContractTest](src/test/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListenerContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-jpa -am -Dtest=JpaAggregateRepositoryCrudTest,JpaEncryptFieldListenerContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-jpa -am verify
```
