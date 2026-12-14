# ddd4j-web-testkit

## 用 HTTP 可观察结果约束不同 Web 宿主

[AbstractWebContractTest](src/main/java/io/ddd4j/web/testkit/AbstractWebContractTest.java)
通过 [WebContractClient.request](src/main/java/io/ddd4j/web/testkit/WebContractClient.java)
发送方法、路径、头和请求体，断言状态、响应头与对外的响应信封。例如 [Ddd4jJavalinWebContractTest](../ddd4j-web-javalin/src/test/java/io/ddd4j/web/javalin/Ddd4jJavalinWebContractTest.java)
继承这套契约，将请求送到 Javalin。具体适配器应把这个窄接口接到自己的 HTTP 栈，保持原生过滤器、异常翻译和结束回调都在调用路径上。

例如 `shouldNotLeakContextBetweenRequests` 连续发出不同上下文的请求，`shouldRejectDuplicateIdempotencyKey`
比较多次调用的可见结果。单独调用过滤器不能证明服务器的安装与顺序正确。增加框架专属行为时放在具体 Web 模块。所有宿主都承诺的
HTTP 行为才进入公共契约。

公共 HTTP 断言通过 WebContractClient 发请求，实际服务器由各 Web 适配器提供。改响应值的相等、哈希或 JSON
表示时用本模块断言。改服务器语义则要从实际适配器运行继承的用例。数据权限 provider 缺失应拒绝访问。

## 按改动定位源码

| 源码入口                                                                                   | 维护时关注的行为                                                                         |
|--------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| [AbstractWebContractTest](src/main/java/io/ddd4j/web/testkit/AbstractWebContractTest.java) | 公共 HTTP 行为由这里声明。新增断言时先判断各原生服务器是否应共享同一可观察结果。         |
| [WebContractClient](src/main/java/io/ddd4j/web/testkit/WebContractClient.java)             | 从测试请求追到具体适配器提供的 HTTP 传输。路径正确但响应异常时确认访问的是已启动的服务。 |
| [WebContractPaths](src/main/java/io/ddd4j/web/testkit/WebContractPaths.java)               | 公共用例的测试路径由此约定。改路径需要同步跟踪各适配器测试应用注册的端点。               |

## 排查顺序

用例设计应把 HTTP 状态、必要的响应头和响应体分开断言，才能定位协议适配问题。测试工具本身构建成功不会执行所有消费模块的契约。

## 已有行为用例

| 要核对的行为                                 | 对应用例                                                                                                                                                                                                                                                                                                                 |
|----------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 响应值的哈希与文本表示契约                   | [WebContractResponseValueContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-testkit/src/test/java/io/ddd4j/web/testkit/WebContractResponseValueContractTest.java) · `responseValueHasTheSameHashAndTextOnEveryLine`                                     |
| 原生 Spring 工厂注入应用提供器并保留标准约束 | [DataPermissionSpringIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-testkit/src/test/java/io/ddd4j/web/testkit/validation/DataPermissionSpringIntegrationTest.java) · `nativeSpringFactoryInjectsApplicationProviderAndKeepsStandardConstraints` |

## 回归

优先运行 [WebContractResponseValueContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-testkit/src/test/java/io/ddd4j/web/testkit/WebContractResponseValueContractTest.java)、[DataPermissionSpringIntegrationTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-testkit/src/test/java/io/ddd4j/web/testkit/validation/DataPermissionSpringIntegrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-testkit -am -Dtest=WebContractResponseValueContractTest,DataPermissionSpringIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-testkit -am verify
```
