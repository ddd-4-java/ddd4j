# ddd4j-auth-license

## 应用启动后，谁能决定许可证有效

软件许可绑定的是应用实例及签发材料，独立于当前 HTTP 用户。该模块接入
TrueLicense，负责签发、安装和运行时校验的格式兼容。改证书格式会同时影响签发方和仍在运行的消费者，改 Spring 装配则只影响验证器何时可用。

[DefaultLicenseAutoConfiguration.licenseVerify](src/main/java/io/ddd4j/auth/license/DefaultLicenseAutoConfiguration.java)
创建验证入口，[LicenseVerify.installLicense](src/main/java/io/ddd4j/auth/license/LicenseVerify.java)
使用应用配置和 [CustomLicenseManager](src/main/java/io/ddd4j/auth/license/manager/CustomLicenseManager.java) 安装证书，后续
`verify`
检查已安装状态。安装失败需要使旧状态失效。卸载时应清理同一份已安装材料。签发路径由 [LicenseCreator](src/main/java/io/ddd4j/auth/license/creator/LicenseCreator.java)
处理。调试旧证书时应保留签发版本、密钥库、主题和存储键，用同一证书走实际消费入口。

`ddd4j-extension-license` 另行提供可编程门面和缓存，不能仅凭两个工件都出现 `LicenseVerify` 或 `CustomLicenseManager`
就互换实现。首先按当前应用导入的包名确认走哪一条许可链。

授权资料的兼容性由真实 JKS 密钥验证。改装配或存储时走签发、安装、验证、卸载完整路径。再篡改许可证，确认安装失败且没有留下已安装状态。

## 按改动定位源码

| 源码入口                                                                                                    | 维护时关注的行为                                                                                         |
|-------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------|
| [DefaultLicenseAutoConfiguration](src/main/java/io/ddd4j/auth/license/DefaultLicenseAutoConfiguration.java) | 从自动装配条件定位生效的验证器和配置来源。证书路径存在但启动失败时，继续检查实际使用的密钥和证书读取器。 |
| [LicenseVerify](src/main/java/io/ddd4j/auth/license/LicenseVerify.java)                                     | 应用运行期间的安装和校验由此进入。替换证书后核对是否还在使用旧的验证状态。                               |
| [CustomLicenseManager](src/main/java/io/ddd4j/auth/license/manager/CustomLicenseManager.java)               | 涉及旧许可证格式时，追到证书的读写和校验实现。历史许可的迁移与新许可签发需要分别核对。                   |

## 排查顺序

处理迁移问题要保留签发端和验证端两份输入，区分文件格式、证书内容和验证配置各自导致的失败。

## 已有行为用例

| 要核对的行为                     | 对应用例                                                                                                                                                                |
|----------------------------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 安装及清理失败后使旧校验结果失效 | [TrueLicenseMigrationTest](src/test/java/io/ddd4j/auth/license/TrueLicenseMigrationTest.java) · `directManagerInvalidatesAfterFailedInstallEvenWhenRuntimeCleanupFails` |

## 回归

优先运行 [TrueLicenseMigrationTest](src/test/java/io/ddd4j/auth/license/TrueLicenseMigrationTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-auth/ddd4j-auth-license -am -Dtest=TrueLicenseMigrationTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-auth/ddd4j-auth-license -am verify
```
