# ddd4j-web-dropwizard

## Bundle 装进 Environment 后才有 Web 边界

[Ddd4jDropwizardWebBundle.run](src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardWebBundle.java) 从宿主配置取出 Web
配置，向 `environment.jersey()`
注册请求过滤器、响应过滤器以及异常映射器。[Ddd4jDropwizardRequestFilter.filter](src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardRequestFilter.java)
建立请求会话。[Ddd4jDropwizardResponseFilter.filter](src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardResponseFilter.java)
在响应端收尾。新增资源方法可以共用这套机制，无需在每个方法里手工注册主体或清理跟踪。

同一应用还可安装 runtime
的 [Ddd4jBundle](../../ddd4j-runtime/ddd4j-runtime-dropwizard/src/main/java/io/ddd4j/dropwizard/Ddd4jBundle.java)。前者管理
Jersey 请求和响应，后者向 Dropwizard lifecycle 注册领域运行时。定位“健康检查正常但 HTTP 缺少请求头”时，从 Web Bundle
是否注册及实际选中的 Jersey 处理器开始。

由 Bundle 向 Jersey 注册 Web 组件。响应过滤器写 header 本身也可能失败。在这条路径恢复外层上下文、关闭 OTel
scope，并允许同一幂等请求重试。

## 按改动定位源码

| 源码入口                                                                                                  | 维护时关注的行为                                                                                  |
|-----------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------------------|
| [Ddd4jDropwizardWebBundle](src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardWebBundle.java)           | 从 Bundle 的 run 追到 Environment 中注册的 Jersey 组件。排查过滤器缺失先确认应用是否安装 Bundle。 |
| [Ddd4jDropwizardRequestFilter](src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardRequestFilter.java)   | 请求端核对认证、拒绝与记录的作用域，跟踪资源方法是否真正被调用。                                  |
| [Ddd4jDropwizardResponseFilter](src/main/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardResponseFilter.java) | 查看成功及错误响应上的头和清理，核对与请求阶段已打开的作用域是否成对。                            |

## 排查顺序

查观测上下文泄漏时要保留前一个请求的结束路径和后一个独立请求的父上下文。

## 已有行为用例

| 要核对的行为                           | 对应用例                                                                                                                                                                                                                                                                          |
|----------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 启动时实际注册过滤器与异常映射器       | [Ddd4jDropwizardWebBundleTest](src/test/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardWebBundleTest.java) · `runRegistersFiltersAndExceptionMappers`                                                                                                                                |
| 写响应头失败后恢复外层上下文并允许重试 | [Ddd4jDropwizardOtelScopeTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-dropwizard/src/test/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardOtelScopeTest.java) · `headerWriteFailureRestoresOuterContextAndAllowsRetry` |

## 回归

优先运行 [Ddd4jDropwizardWebBundleTest](src/test/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardWebBundleTest.java)、[Ddd4jDropwizardOtelScopeTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-web/ddd4j-web-dropwizard/src/test/java/io/ddd4j/web/dropwizard/Ddd4jDropwizardOtelScopeTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-web/ddd4j-web-dropwizard -am -Dtest=Ddd4jDropwizardWebBundleTest,Ddd4jDropwizardOtelScopeTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-web/ddd4j-web-dropwizard -am verify
```
