# ddd4j-data-crypto

## 从持久化字段到密码策略

实体监听器拿到的是一个字段值，密码实现需要的是算法、密钥和服务环境。本模块用 [Ddd4jFieldCryptoHandler](src/main/java/io/ddd4j/data/crypto/handler/Ddd4jFieldCryptoHandler.java)
把这两种接口接起来。JPA
的 [JpaEncryptFieldListener.resolveHandler](../ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/crypto/JpaEncryptFieldListener.java)
从 `ServiceLoader<CryptoStrategy>` 取第一个策略，再把它交给字段处理器。应用需要的密钥服务由具体策略提供，实体无需持有客户端。

修改前先确定返回值的消费者。[Ddd4jFieldCryptoHandler.decrypt](src/main/java/io/ddd4j/data/crypto/handler/Ddd4jFieldCryptoHandler.java)
对非字符串、空串和解密失败保留原值。[DefaultCryptoProvider](src/main/java/io/ddd4j/data/crypto/provider/DefaultCryptoProvider.java)
还提供 HMAC，字段往返成功不能说明签名也正确。若要改变失败时是否允许读取，从 ORM 的加载路径核对影响，别让读取旧记录的行为随算法替换而改变。

字段处理器会区分 null、非字符串和空值。变更解密时分别测试远端返回明文和策略失败时的原值处理。不要把输入密文误当作远端的解密结果。HTTP
协议字段归具体策略。

实现入口见 [Ddd4jFieldCryptoHandler](src/main/java/io/ddd4j/data/crypto/handler/Ddd4jFieldCryptoHandler.java)、[FlksecCryptoStrategy](src/main/java/io/ddd4j/data/crypto/strategy/FlksecCryptoStrategy.java)。

## 按改动定位源码

| 源码入口                                                                                           | 维护时关注的行为                                                                       |
|----------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------|
| [Ddd4jFieldCryptoHandler](src/main/java/io/ddd4j/data/crypto/handler/Ddd4jFieldCryptoHandler.java) | 从字段处理入口检查策略选择、明文与密文的交界。排查解密失败时保留写入时使用的策略标识。 |
| [DefaultCryptoProvider](src/main/java/io/ddd4j/data/crypto/provider/DefaultCryptoProvider.java)    | 新增或替换算法时先核对策略如何注册、按什么键查找，以及找不到策略时的行为。             |
| [NoOpCryptoStrategy](src/main/java/io/ddd4j/data/crypto/strategy/NoOpCryptoStrategy.java)          | 无加解密的路径有自己的实现，必须和启用加密的写入、读取分别检查。                       |

## 排查顺序

用存量密文核对读兼容性。仅用同一份新配置生成并解开密文，无法发现切换策略后旧值的读取问题。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                                                                                                                                                        |
|----------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 加解密往返以及解密失败时保留输入 | [Ddd4jFieldCryptoHandlerContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-crypto/src/test/java/io/ddd4j/data/crypto/handler/Ddd4jFieldCryptoHandlerContractTest.java) · `encryptsDecryptsAndPreservesInputWhenDecryptFails` |
| 远端返回的业务错误能够传给调用方 | [FlksecCryptoHttpContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-crypto/src/test/java/io/ddd4j/data/crypto/strategy/FlksecCryptoHttpContractTest.java) · `remoteBusinessErrorIsPropagated`                                |

## 回归

优先运行 [Ddd4jFieldCryptoHandlerContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-crypto/src/test/java/io/ddd4j/data/crypto/handler/Ddd4jFieldCryptoHandlerContractTest.java)、[FlksecCryptoHttpContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-crypto/src/test/java/io/ddd4j/data/crypto/strategy/FlksecCryptoHttpContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-crypto -am -Dtest=Ddd4jFieldCryptoHandlerContractTest,FlksecCryptoHttpContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-crypto -am verify
```
