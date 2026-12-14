# ddd4j-extension-qrcode

## 一批二维码如何保留逐项反馈

[DefaultQrCodeService.generate](src/main/java/io/ddd4j/extension/qrcode/DefaultQrCodeService.java) 把单项请求交给 ZXing
的 `QRCodeWriter` 编码。解码端从图像构造 `BinaryBitmap`，交给
`MultiFormatReader`。[DefaultQrCodeService.generateBatch](src/main/java/io/ddd4j/extension/qrcode/DefaultQrCodeService.java)
先检查批量上限，再逐项提交任务，按输入顺序收集结果。某项失败会留下对应的失败结果。遇到中断会恢复线程中断标志。调用方可据输入身份重试失败项，无需把后面成功生成的图片丢掉。

模板元数据由 [QrCodeTemplateRegistry.find](src/main/java/io/ddd4j/extension/qrcode/template/QrCodeTemplateRegistry.java)
查询，资源定位由 [QrCodeResourceResolver](src/main/java/io/ddd4j/extension/qrcode/resource/QrCodeResourceResolver.java)
承担。模板选择、图像编码和业务投放是三个不同时间点。定位“模板正确但成品错误”时，先看实际送给生成接口的请求和资源，再看生成字节能否被解码。

生成和解码应保留关联元数据。批次保持输入顺序，单项失败允许其余项成功。绑定文字时不要修改已注册的模板。用同一模板连续生成两次可观察到误修改。

## 按改动定位源码

| 源码入口                                                                                               | 维护时关注的行为                                                                   |
|--------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------|
| [DefaultQrCodeService](src/main/java/io/ddd4j/extension/qrcode/DefaultQrCodeService.java)              | 沿单张生成、解码、批量生成和关闭四个入口追资源生命周期。批量出错时保留具体失败项。 |
| [QrCodeTemplateRegistry](src/main/java/io/ddd4j/extension/qrcode/template/QrCodeTemplateRegistry.java) | 同一输入使用不同模板得到不同效果时，先核对所选模板和默认模板。                     |
| [QrCodeResourceResolver](src/main/java/io/ddd4j/extension/qrcode/resource/QrCodeResourceResolver.java) | 二维码内容正确但图片资源缺失时，从模板传入的资源引用追到解析结果。                 |

## 排查顺序

修改渲染先用生成结果重新解码核对载荷，再检查样式和资源。可读内容和图像外观是两个独立验收点。

## 已有行为用例

| 要核对的行为                   | 对应用例                                                                                                                                           |
|--------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------|
| 批量处理有序以及部分失败的语义 | [DefaultQrCodeServiceTests](src/test/java/io/ddd4j/extension/qrcode/DefaultQrCodeServiceTests.java) · `batchIsOrderedAndNonAtomic`                 |
| 模板的注册、查询和移除         | [QrCodeTemplateRegistryTests](src/test/java/io/ddd4j/extension/qrcode/template/QrCodeTemplateRegistryTests.java) · `registerFindAndRemoveTemplate` |

## 回归

优先运行 [DefaultQrCodeServiceTests](src/test/java/io/ddd4j/extension/qrcode/DefaultQrCodeServiceTests.java)、[QrCodeTemplateRegistryTests](src/test/java/io/ddd4j/extension/qrcode/template/QrCodeTemplateRegistryTests.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-extensions/ddd4j-extension-qrcode -am -Dtest=DefaultQrCodeServiceTests,QrCodeTemplateRegistryTests -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-extensions/ddd4j-extension-qrcode -am verify
```
