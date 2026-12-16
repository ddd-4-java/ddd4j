# ddd4j-sample-dropwizard

**从 [DropwizardOrderApplication](src/main/java/io/ddd4j/sample/dropwizard/DropwizardOrderApplication.java)
的两个阶段读起。** `initialize` 安装框架 Bundle 并确定当前应用的幂等缓存名。`run` 接收配置和 Environment，决定缓存生命周期、交易数据库和
Jersey 资源。两次启动即使在同一 JVM，也不应误删对方的缓存。

## 运行前先看哪份配置

以 `server` 参数和 [dropwizard-order.yml](src/main/resources/dropwizard-order.yml) 启动。该文件中的业务连接器监听
8086，管理连接器监听
8087。探针指向业务端口。[DropwizardOrderConfiguration](src/main/java/io/ddd4j/sample/dropwizard/DropwizardOrderConfiguration.java)
将 `catalogJdbcUrl`、`catalogDbUser`、`catalogDbPassword` 和 `ddd4jWeb` 映射到对象。

- JDBC URL
  为空白时走 [CatalogRuntime](../ddd4j-sample-bootstrap/src/main/java/io/ddd4j/sample/bootstrap/CatalogRuntime.java)
  的无参入口，按环境变量配置专用库。显式提供 URL 时，用户名和密码也从配置取得。
- 默认 Web 模式为 `DISABLED`
  。开启强制认证后，[AuthenticationResource](src/main/java/io/ddd4j/sample/dropwizard/AuthenticationResource.java) 在
  `POST /api/auth/tokens/{userId}` 提供公开身份入口。拿到 Bearer 后用同一租户访问交易。

## 业务注册和缓存注册分别检查

```mermaid
flowchart TD
    A["initialize 安装 Ddd4jBundle 与 Web Bundle"] --> B["run 读取 Environment"] --> C["创建交易 API"] --> D["Jersey 注册 CatalogTradeResource"] --> E["共享 CatalogResource 与 MyBatis"]
    B -->|启用幂等| F["注册 Managed 生命周期"] --> G["启动时按需建缓存"] --> H["停止时按所有权移除"]
    B -->|禁用幂等| I["不分配本地缓存"]
```

[CatalogTradeResource](src/main/java/io/ddd4j/sample/dropwizard/adapter/web/resource/CatalogTradeResource.java) 把
`/api`
下的商品、订单和支付请求交给 [CatalogResource](../ddd4j-sample-adapter-http/src/main/java/io/ddd4j/sample/adapter/http/jaxrs/CatalogResource.java)
。创建订单后用相同租户查明细，支付时携带幂等键。[MybatisTradeSession](../ddd4j-sample-infrastructure-mybatis/src/main/java/io/ddd4j/sample/infrastructure/mybatis/MybatisTradeSession.java)
在回调成功时提交，明细插入失败则随主行回滚。不要把 `Environment` 注册成功当作交易提交证据。

缓存名包含当前应用的 UUID。`Managed.start` 调用 `buildLocalIfAbsent`，`stop` 调用 `unregisterLocalIfOwned`
。若调用方已有同名缓存或运行中替换了实例，关闭过程必须保留它。禁用幂等时不应额外创建一个空缓存。

## 失败时从哪里取证

访问了管理端口时先修正请求地址。只有启用认证后失败则比较 `ddd4jWeb` 和公开路径。若创建成功而重试行为变化，分别检查缓存名、租户、幂等键和数据库保存的付款金额。

## 在本模块验证

[NativeDefaultTest](src/test/java/io/ddd4j/sample/dropwizard/NativeDefaultTest.java) 以
`stockYamlRunsAnonymousOrderThroughNativeHttp` 校验原生配置，以 `managedCachesAreUniqueAndPreserveAnExistingCache`、
`failedNativeBootReleasesItsManagedCache` 和 `shutdownPreservesCallerReplacementAndLoadingCache` 检查缓存所有权。

| 观察结果                         | 代码中的断言                                                                                                                     |
|----------------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| 匿名默认入口完成创建、支付及查询 | [NativeDefaultTest](src/test/java/io/ddd4j/sample/dropwizard/NativeDefaultTest.java) · `anonymousDefaultRunsCreateAddPayAndFind` |

## 从仓库根目录启动

用 [本线 JDK](../README.md#runtime-lines) 和 Docker 完成回归，按[样例数据库说明](../README.md#启动默认订单示例)设置专用库的连接变量。启动时只加载本模块生产类和运行时依赖。

```sh
module=ddd4j-samples/ddd4j-sample-dropwizard
./mvnw -pl "$module" -am -DincludeScope=runtime \
    -Dmdep.outputFile=target/runtime-classpath.txt verify dependency:build-classpath
java -cp "$module/target/classes:$(cat "$module/target/runtime-classpath.txt")" \
    io.ddd4j.sample.dropwizard.DropwizardOrderApplication \
    server "$module/src/main/resources/dropwizard-order.yml"
```

在另一终端从仓库根目录执行[交易探针](../scripts/check_catalog_trade.py)。`BASE_URL`
使用实际监听地址，不附加交易路由。探针会写入测试数据。其他参数见[模块说明](README.md)。

```sh
python3 ddd4j-samples/scripts/check_catalog_trade.py "$BASE_URL" --mode default
```
