# ddd4j-web-vertx

## Router 切到工作线程后，谁持有请求上下文

[Ddd4jVertxWeb.install](src/main/java/io/ddd4j/web/vertx/Ddd4jVertxWeb.java) 依次挂入上下文、认证和 failure
handler，并注册就绪路由。请求是否继续到业务 handler
由当前路由链决定。[Ddd4jVertxWeb.finish](src/main/java/io/ddd4j/web/vertx/Ddd4jVertxWeb.java)
集中完成请求期资源的释放，提前拒绝也必须到达相应的结束路径。

调用阻塞仓储时，[Ddd4jVertxContext.executeBlocking](src/main/java/io/ddd4j/web/vertx/Ddd4jVertxContext.java)
将请求上下文和主体带到工作线程，执行结束后恢复现场。排查相邻请求串租户，需要把
RoutingContext、异步工作段和响应结束三处放在一起看。直接在事件循环上设置一个 ThreadLocal 无法覆盖这条链。

重点看请求还在获取幂等租约时连接被重置的分支。提前写响应或 TCP reset 都可能越过普通 handler 的结尾。释放未使用的租约后，相同
key 的下一请求应能重试。

## 按改动定位源码

| 源码入口                                                                     | 维护时关注的行为                                                                   |
|------------------------------------------------------------------------------|------------------------------------------------------------------------------------|
| [Ddd4jVertxWeb](src/main/java/io/ddd4j/web/vertx/Ddd4jVertxWeb.java)         | 沿 Router 安装顺序定位正常、失败及提前结束的 handler。响应结束时检查 finish 清理。 |
| [Ddd4jVertxContext](src/main/java/io/ddd4j/web/vertx/Ddd4jVertxContext.java) | 经过 executeBlocking 的请求要追踪从事件循环到工作线程、再返回的上下文。            |

## 排查顺序

遇到响应已结束或线程残留时，保留是否调用 next、是否已结束响应和当前 Vert.x Context 三项，先确定请求在哪里停止。

## 已有行为用例

| 要核对的行为                             | 对应用例                                                                                                                                                                                                                                                            |
|------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 服务器提前返回时释放工作线程上的未用租约 | [Ddd4jVertxEarlyResponseTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-vertx/src/test/java/io/ddd4j/web/vertx/Ddd4jVertxEarlyResponseTest.java) · `serverSideEarlyResponseReleasesUnusedLeaseOnWorker` |
| 请求首选语言的解析                       | [Ddd4jVertxWebContractTest](src/test/java/io/ddd4j/web/vertx/Ddd4jVertxWebContractTest.java) · `resolvesPreferredRequestLanguage`                                                                                                                                   |

## 回归

优先运行 [Ddd4jVertxEarlyResponseTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-vertx/src/test/java/io/ddd4j/web/vertx/Ddd4jVertxEarlyResponseTest.java)、[Ddd4jVertxWebContractTest](src/test/java/io/ddd4j/web/vertx/Ddd4jVertxWebContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-vertx -am -Dtest=Ddd4jVertxEarlyResponseTest,Ddd4jVertxWebContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-vertx -am verify
```
