# ddd4j-extension-pf4j

## 为什么选择扩展需要插件 ID 和扩展点 ID

[PluginUtils.getExtensionPoint](src/main/java/io/ddd4j/extension/pf4j/util/PluginUtils.java) 先以类型和 pluginId 向 PF4J
取候选，再按实现类上的 [ExtensionMapping](src/main/java/io/ddd4j/extension/pf4j/annotation/ExtensionMapping.java) 的 id
挑选对象。参数为空或没有匹配项时返回 `null`。因此宿主需要给候选实现声明映射，并在调用时同时持有插件身份和扩展身份。类名本身不构成这项路由契约。

[AuthcExtensionPointAdapter](src/main/java/io/ddd4j/extension/pf4j/point/authc/AuthcExtensionPointAdapter.java)
将请求中的认证材料交给专用钩子，[ServletRequestExtensionPoint](src/main/java/io/ddd4j/extension/pf4j/point/web/ServletRequestExtensionPoint.java)
暴露请求包装能力。插件发现和扩展选择归 PF4J 接入层。是否启用某个插件、如何解释认证结果、是否继续业务请求，由安装扩展的宿主决定。

插件扩展点的 Servlet 参数是插件作者编译时可见的签名。改鉴权扩展或升级 Servlet
依赖时，先核对当前版本线命名空间，再运行扩展点签名回归。更换参数类型会影响已编译的插件。

## 按改动定位源码

| 源码入口                                                                                                          | 维护时关注的行为                                                                                    |
|-------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------|
| [ExtensionMapping](src/main/java/io/ddd4j/extension/pf4j/annotation/ExtensionMapping.java)                        | 插件使用此注解声明 id、title、ver 和 desc。变更元数据时对照已标注的扩展类型与读取这些字段的调用方。 |
| [AuthcExtensionPointAdapter](src/main/java/io/ddd4j/extension/pf4j/point/authc/AuthcExtensionPointAdapter.java)   | 按 header、请求和结果三个回调核对认证扩展在哪一步改变了处理结果。                                   |
| [ServletRequestExtensionPoint](src/main/java/io/ddd4j/extension/pf4j/point/web/ServletRequestExtensionPoint.java) | Servlet 接入方通过该扩展契约提供请求信息，改签名时一并追踪调用者和插件实现。                        |

## 排查顺序

插件已加载但未生效时，先确认扩展点类型及映射匹配，再查认证回调有无短路。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                      |
|------------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------|
| 扩展点引用本分支对应的 Servlet API | [Pf4jServletContractTest](src/test/java/io/ddd4j/extension/pf4j/Pf4jServletContractTest.java) · `pluginExtensionPointsUseThisLinesServletApi` |

## 回归

优先运行 [Pf4jServletContractTest](src/test/java/io/ddd4j/extension/pf4j/Pf4jServletContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-extensions/ddd4j-extension-pf4j -am -Dtest=Pf4jServletContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-extensions/ddd4j-extension-pf4j -am verify
```
