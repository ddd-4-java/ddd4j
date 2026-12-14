# ddd4j-extension-excel

## 导入结果由读监听器决定

[ExcelKit.importExcel](src/main/java/io/ddd4j/extension/excel/ExcelKit.java)
把输入流、表头类型和监听器交给 [ExcelImporter.importExcel](src/main/java/io/ddd4j/extension/excel/importer/ExcelImporter.java)
。EasyExcel 驱动逐行回调。默认监听器收集行与错误，并通过 `toResult`
交回给调用者。传入自定义监听器时，只有错误收集类型会形成这份结果，其他监听器的输出由它自己的回调消费。因此返回空结果本身不能用来判断文件有无数据。

解析异常保留原因为 [BizRuntimeException](../../ddd4j-core/src/main/java/io/ddd4j/core/exception/BizRuntimeException.java)
，调用方可以识别 `excel.import.failed`
。大表可用 [BatchReadListener](src/main/java/io/ddd4j/extension/excel/importer/BatchReadListener.java)
在达到批大小和读到表尾时分别刷新。入库事务和部分批次失败后的处理属于批次消费者。本模块负责解析、批次交付与结果表达。生成模板报表则沿 [ExcelFiller](src/main/java/io/ddd4j/extension/excel/fill/ExcelFiller.java)
写出，避免把导出资源管理放进导入监听器。

区分可重复读取的字节数组流与只能消费一次的模板流。改模板填充时检查缓冲和复用路径。改导入导出时用实际工作簿往返，核对单元格值以及冻结、样式等选项。

## 按改动定位源码

| 源码入口                                                                                    | 维护时关注的行为                                                                     |
|---------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------|
| [ExcelKit](src/main/java/io/ddd4j/extension/excel/ExcelKit.java)                            | 从导入或导出的公开入口确认工作簿、模型类型和流由谁提供。检查异常时保留输入行和字段。 |
| [BatchReadListener](src/main/java/io/ddd4j/extension/excel/importer/BatchReadListener.java) | 在到达批量边界和读取最后不足一批时分别检查回调条数，定位漏行或重复提交。             |
| [ExcelFiller](src/main/java/io/ddd4j/extension/excel/fill/ExcelFiller.java)                 | 模板填充走独立路径。排查空单元格时先确认模板占位和传入数据的结构。                   |

## 排查顺序

调整导入转换时分别看单元格值、转换结果和批次提交结果。处理流的改动还需核对调用方是否继续使用该流。

## 已有行为用例

| 要核对的行为               | 对应用例                                                                                                                                                                                                                                                                                                                           |
|----------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 导出的工作簿可读回相同数据 | [ExcelKitTest](src/test/java/io/ddd4j/extension/excel/ExcelKitTest.java) · `export_then_read_should_return_same_data`                                                                                                                                                                                                              |
| 输入流复用及原流的关闭权   | [ExcelFillerTemplateStreamContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-extensions/ddd4j-extension-excel/src/test/java/io/ddd4j/extension/excel/fill/ExcelFillerTemplateStreamContractTest.java) · `byteArrayStreamIsReusedAndOtherStreamsAreBufferedWithoutClosingSource` |

## 回归

优先运行 [ExcelKitTest](src/test/java/io/ddd4j/extension/excel/ExcelKitTest.java)、[ExcelFillerTemplateStreamContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-extensions/ddd4j-extension-excel/src/test/java/io/ddd4j/extension/excel/fill/ExcelFillerTemplateStreamContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-extensions/ddd4j-extension-excel -am -Dtest=ExcelKitTest,ExcelFillerTemplateStreamContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-extensions/ddd4j-extension-excel -am verify
```
