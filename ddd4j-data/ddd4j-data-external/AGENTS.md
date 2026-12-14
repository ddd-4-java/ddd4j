# ddd4j-data-external

## 外部数据与调用方之间的缓存边界

[WeatherTemplate.getWeather](src/main/java/io/ddd4j/data/external/weather/WeatherTemplate.java)
收到城市编码后，先从 [CacheKit](../../ddd4j-cache/src/main/java/io/ddd4j/cache/CacheKit.java)
读取，命中即返回。未命中才请求天气接口，只把非空结果写回。因此调用方连续收到空结果和读到上一份缓存数据有不同的排查路径，缓存提供器的接入也会影响外部请求次数。

同属数据查询，[GeoBaiduTemplate](src/main/java/io/ddd4j/data/external/geo/GeoBaiduTemplate.java)
的地理查询和 [IpRegionTemplate](src/main/java/io/ddd4j/data/external/region/IpRegionTemplate.java)
的地域解析各有自己的输入和数据来源。供应商请求、应答字段及地址转换属于相应模板。领域服务可以消费查询结果，聚合与事件仓储无需知道天气缓存或供应商协议。

地理查询先编码输入，再解析服务商响应。改地区查询缓存时，区分命中、服务商业务错误和 HTTP 错误：失败结果不能遮蔽下一次成功查询。用各提供商的
HTTP 夹具核对缓存期限，地址和 IP 的响应结构要分开处理。

## 按改动定位源码

| 源码入口                                                                              | 维护时关注的行为                                                                       |
|---------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------|
| [GeoBaiduTemplate](src/main/java/io/ddd4j/data/external/geo/GeoBaiduTemplate.java)    | 地理服务从请求参数、外部响应到本地模型逐项对应。检查经纬度、空结果及服务端错误的转换。 |
| [IpRegionTemplate](src/main/java/io/ddd4j/data/external/region/IpRegionTemplate.java) | 按实际 IP 输入定位查询结果和失败分支。对照外部字段变更时优先保留一份原始响应。         |
| [WeatherTemplate](src/main/java/io/ddd4j/data/external/weather/WeatherTemplate.java)  | 天气查询有单独的远端响应格式。处理结构变化应核对反序列化和业务状态两个环节。           |

## 排查顺序

外部服务排障可以用录制响应或模拟 HTTP 区分请求构建、网络错误、响应映射。模拟响应验证不了真实服务凭据。

## 已有行为用例

| 要核对的行为                       | 对应用例                                                                                                                                                                                                                                                                 |
|------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| HTTP 失败后位置查询的返回值        | [GeoBaiduHttpContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-external/src/test/java/io/ddd4j/data/external/geo/GeoBaiduHttpContractTest.java) · `failedHttpResponseReturnsEmptyLocation`           |
| 提供方或 HTTP 出错时不缓存错误结果 | [BaiduRegionHttpContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-external/src/test/java/io/ddd4j/data/external/region/BaiduRegionHttpContractTest.java) · `providerErrorAndHttpFailureAreNotCached` |

## 回归

优先运行 [GeoBaiduHttpContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-external/src/test/java/io/ddd4j/data/external/geo/GeoBaiduHttpContractTest.java)、[BaiduRegionHttpContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-data/ddd4j-data-external/src/test/java/io/ddd4j/data/external/region/BaiduRegionHttpContractTest.java)。

从仓库根目录可先执行以下定向回归，再用第二条命令检查整个模块。

```sh
./mvnw -pl ddd4j-data/ddd4j-data-external -am -Dtest=GeoBaiduHttpContractTest,BaiduRegionHttpContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-data/ddd4j-data-external -am verify
```
