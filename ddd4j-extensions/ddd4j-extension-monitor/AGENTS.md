# ddd4j-extension-monitor

## 同一条告警如何抵达不同机器人

[DingTalkRobotSender.send](src/main/java/io/ddd4j/extension/monitor/channel/dingtalk/DingTalkRobotSender.java) 将告警包装为
Markdown，交给 [DingTalkClient.sendMarkdown](src/main/java/io/ddd4j/extension/monitor/channel/dingtalk/DingTalkClient.java)。[FeishuRobotSender.send](src/main/java/io/ddd4j/extension/monitor/channel/feishu/FeishuRobotSender.java)
组装飞书消息结构，再调用 [FeishuClient.send](src/main/java/io/ddd4j/extension/monitor/channel/feishu/FeishuClient.java)
。企业微信客户端又有独立的 webhook 参数。调用方依赖本扩展的 [Sender](src/main/java/io/ddd4j/extension/monitor/Sender.java)
，飞书载荷经 [JsonKit](../../ddd4j-kit/src/main/java/io/ddd4j/kit/lang/JsonKit.java) 序列化。发送器拥有消息排版与平台载荷，客户端拥有地址、签名参数和
HTTP 请求。

新增告警内容时，看哪些平台需要改变消息体。处理签名错误时，从目标平台的客户端追踪。产生告警的业务调用方不应拼
webhook，也不应以某个机器人的返回格式规定其他平台的接口。

消息体和签名按机器人协议分别维护。改飞书请求时覆盖配置 secret 和未配置 secret 的两种报文。改钉钉 Markdown 时验证
title、text 及提醒列表形成有效 JSON。测试使用捕获到的 HTTP 请求核对实际发送内容。

## 按改动定位源码

| 源码入口                                                                                        | 维护时关注的行为                                                               |
|-------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------|
| [DingTalkClient](src/main/java/io/ddd4j/extension/monitor/channel/dingtalk/DingTalkClient.java) | 检查钉钉请求地址、消息字段与平台响应码，发送结果应以客户端实际处理的响应为准。 |
| [FeishuClient](src/main/java/io/ddd4j/extension/monitor/channel/feishu/FeishuClient.java)       | 飞书消息按其平台格式编码。调整模板时核对生成的请求体和返回的业务状态。         |
| [WeComClient](src/main/java/io/ddd4j/extension/monitor/channel/wecom/WeComClient.java)          | 企业微信有独立的接收端和消息形态。排查告警漏发应保留目标渠道与响应内容。       |

## 排查顺序

新增一种消息格式时，从目标平台的客户端追到实际出站请求，再分别考虑网络失败和 HTTP 成功但平台拒绝。

## 已有行为用例

| 要核对的行为                | 对应用例                                                                                                                                             |
|-----------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------|
| Markdown 通知出站请求的签名 | [DingTalkClientTest](src/test/java/io/ddd4j/extension/monitor/channel/dingtalk/DingTalkClientTest.java) · `sendMarkdownShouldPostValidSignedRequest` |
| 配置密钥后的出站请求签名    | [FeishuClientTest](src/test/java/io/ddd4j/extension/monitor/channel/feishu/FeishuClientTest.java) · `sendWithSecretShouldPostValidSignedRequest`     |

## 回归

优先运行 [DingTalkClientTest](src/test/java/io/ddd4j/extension/monitor/channel/dingtalk/DingTalkClientTest.java)、[FeishuClientTest](src/test/java/io/ddd4j/extension/monitor/channel/feishu/FeishuClientTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-extensions/ddd4j-extension-monitor -am -Dtest=DingTalkClientTest,FeishuClientTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-extensions/ddd4j-extension-monitor -am verify
```
