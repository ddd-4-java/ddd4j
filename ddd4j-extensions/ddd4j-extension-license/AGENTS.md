# ddd4j-extension-license

## 缓存命中后，许可证为什么仍会失效

[LicenseKit.verifyResult](src/main/java/io/ddd4j/extension/license/LicenseKit.java)
先处理功能开关，再调用 [LicenseVerify.verifyResult](src/main/java/io/ddd4j/extension/license/LicenseVerify.java)
。未成功安装有独立的返回状态。命中缓存仍会校验许可证。未命中则读取、验签、校验并写入缓存。失败会清理相应条目并返回可区分的状态。缓存的是已读出的许可信息，调用者每次仍需看本次验证结果。

[LicenseCache](src/main/java/io/ddd4j/extension/license/LicenseCache.java)
借用 [CacheKit](../../ddd4j-cache/src/main/java/io/ddd4j/cache/CacheKit.java)
存取许可信息。[CustomLicenseManager](src/main/java/io/ddd4j/extension/license/manager/CustomLicenseManager.java)
负责证书内容及机器约束，环境数据由 [LicenseMachineInfoProvider](src/main/java/io/ddd4j/extension/license/machine/LicenseMachineInfoProvider.java)
提供。Spring 应用在何时安装许可由上层决定。更新证书安装、缓存键或硬件识别时，应沿旧证书失效到新证书可用的完整路径检查。

验证包含生成、安装、校验和缓存。机器序列号缺失应给出授权不匹配结果。未安装时应返回对应失败状态。改缓存序列化时保留许可证信息用于远程缓存的能力。

## 按改动定位源码

| 源码入口                                                                                                       | 维护时关注的行为                                                                         |
|----------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------|
| [LicenseKit](src/main/java/io/ddd4j/extension/license/LicenseKit.java)                                         | 沿签发、安装、验证和缓存清理区分四种状态。更换许可文件时，先确认应用读取的实例和缓存项。 |
| [LicenseMachineInfoProvider](src/main/java/io/ddd4j/extension/license/machine/LicenseMachineInfoProvider.java) | 核对机器指纹采集到的字段，再对照许可证中的限制，保留缺少某个字段时的行为。               |
| [CustomLicenseManager](src/main/java/io/ddd4j/extension/license/manager/CustomLicenseManager.java)             | 涉及签名、证书格式和验证失败时，从真正读写证书的实现定位。                               |

## 排查顺序

调查错误接受或拒绝许可时，应分开核对签名有效性、有效期、机器限制，以及结果是否来自缓存。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                                                                                                                                                                                   |
|--------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 许可签发、安装、校验及结果缓存 | [LicenseKitTest](src/test/java/io/ddd4j/extension/license/LicenseKitTest.java) · `shouldGenerateInstallVerifyAndCacheLicenseEndToEnd`                                                                                                                                                                      |
| 缺少机器序列号时报告许可不匹配 | [CustomLicenseManagerContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-extensions/ddd4j-extension-license/src/test/java/io/ddd4j/extension/license/manager/CustomLicenseManagerContractTest.java) · `missingMachineSerialNumberReportsLicenseMismatch` |

## 回归

优先运行 [LicenseKitTest](src/test/java/io/ddd4j/extension/license/LicenseKitTest.java)、[CustomLicenseManagerContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-extensions/ddd4j-extension-license/src/test/java/io/ddd4j/extension/license/manager/CustomLicenseManagerContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-extensions/ddd4j-extension-license -am -Dtest=LicenseKitTest,CustomLicenseManagerContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-extensions/ddd4j-extension-license -am verify
```
