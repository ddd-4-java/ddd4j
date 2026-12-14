# ddd4j-web-quarkus

## 一次 JAX-RS 请求跨过两个过滤回调

[Ddd4jQuarkusWebConfiguration](src/main/java/io/ddd4j/web/quarkus/Ddd4jQuarkusWebConfiguration.java)
把配置转换为访问策略。[Ddd4jQuarkusWebFilter.request](src/main/java/io/ddd4j/web/quarkus/Ddd4jQuarkusWebFilter.java)
提取上下文、执行认证和幂等检查，并把后续需要的 session、跟踪数据放到 request
property。资源可以通过 [TenantAwareResource](src/main/java/io/ddd4j/web/quarkus/TenantAwareResource.java) 读取当前请求的租户和主体。

[Ddd4jQuarkusWebFilter.response](src/main/java/io/ddd4j/web/quarkus/Ddd4jQuarkusWebFilter.java) 回写 request ID、trace
ID，以 HTTP 状态完成 session，再结束 span、关闭 scope 并移除属性。应用启动时的 CDI 服务注册归 Quarkus runtime。同一服务在两个
HTTP 请求中看到的身份差异，要从此处的请求过滤和清理追踪。

过滤器须由 CDI 发现。认证失败会提前结束请求，幂等完成也可能抛错。两条路径都要关闭请求作用域。改过滤器优先级时在真实容器确认过滤器执行过，再核对响应。

## 按改动定位源码

| 源码入口                                                                                             | 维护时关注的行为                                                  |
|------------------------------------------------------------------------------------------------------|-------------------------------------------------------------------|
| [Ddd4jQuarkusWebFilter](src/main/java/io/ddd4j/web/quarkus/Ddd4jQuarkusWebFilter.java)               | 分别沿 request 与 response 入口检查身份、租户信息和短路后的响应。 |
| [Ddd4jQuarkusWebConfiguration](src/main/java/io/ddd4j/web/quarkus/Ddd4jQuarkusWebConfiguration.java) | 过滤规则或配置未生效时，先核对 Quarkus 配置到本模块参数的绑定。   |
| [TenantAwareResource](src/main/java/io/ddd4j/web/quarkus/TenantAwareResource.java)                   | 从资源侧读取租户信息，核对与过滤器建立的同一请求上下文能否衔接。  |

## 排查顺序

保留一组相邻但租户不同的请求。从资源读取的值可区分请求过滤失败与后续清理遗漏。

## 已有行为用例

| 要核对的行为                 | 对应用例                                                                                                                                                                                                                                                                 |
|------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| CDI 实际发现请求过滤器       | [Ddd4jQuarkusFilterCdiContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-quarkus/src/test/java/io/ddd4j/web/quarkus/Ddd4jQuarkusFilterCdiContractTest.java) · `filterIsDiscoveredByCdi`                 |
| 幂等收尾失败仍释放请求作用域 | [Ddd4jQuarkusOtelScopeTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-quarkus/src/test/java/io/ddd4j/web/quarkus/Ddd4jQuarkusOtelScopeTest.java) · `idempotencyCompletionFailureMustStillCloseRequestScopes` |

## 回归

优先运行 [Ddd4jQuarkusFilterCdiContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-quarkus/src/test/java/io/ddd4j/web/quarkus/Ddd4jQuarkusFilterCdiContractTest.java)、[Ddd4jQuarkusOtelScopeTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-quarkus/src/test/java/io/ddd4j/web/quarkus/Ddd4jQuarkusOtelScopeTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-quarkus -am -Dtest=Ddd4jQuarkusFilterCdiContractTest,Ddd4jQuarkusOtelScopeTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-quarkus -am verify
```
