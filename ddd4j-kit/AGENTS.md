# ddd4j-kit：DDD4J 共用的 Java 工具层

## 为什么单独放一个 Kit

从数据库恢复聚合需要拷贝属性，用方法引用表达查询需要拿到属性名，发出事件需要约定 JSON 的时间格式。这些操作在 Core、数据适配器和
Web、MQ 中反复出现。Kit 提供可从不同宿主调用的 Java 实现，让这些模块复用同一份值处理行为，并各自决定要转换什么、允许哪些输入、如何处理失败。

依赖方向从 Core 和各适配器指向 Kit。Kit 的生产 POM 没有 DDD4J 兄弟模块依赖，也没有 Spring 依赖。当前 `2.0.x` 以 JDK 17
为基线。多种工具沿用 Hutool 的实现，Bean、JSON、Lambda、路径匹配、Snowflake 和密码工具另有本项目维护的语义。维护共享入口时先确认调用的是
Kit 自己的方法还是继承的上游方法，二者都可能出现在 `StrKit.xxx`
这种写法里。 [模块 POM](pom.xml) · [Core POM](../ddd4j-core/pom.xml)

依赖范围以本模块 POM 为准。Hutool Core、Hutool Crypto、Jackson databind、Commons Lang 和 TTL 在普通依赖中。Hutool HTTP/JSON 与
Pinyin4j 为可选依赖，`GraphKit` 所用的 Guava 是 `provided`。POM 还声明可选的 `provided` Servlet API，当前
`IpKit.getRemoteAddr(Object)`
的实现通过反射适配请求对象。调用可选功能时，应从消费模块的实际类路径确认相应库如何进入应用。 [模块依赖声明](pom.xml#L18) · [IpKit](src/main/java/io/ddd4j/kit/web/IpKit.java)

## 五个包各负责哪一段

| 包        | 维护对象和职责                                                                                                                                                                |
|-----------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `lang`    | 值和容器转换、Bean 映射、JSON、方法引用、日期与序列号，以及可独立调用的算法和兼容工具。跨模块共享最多，下面按实际调用展开。[lang 源码](src/main/java/io/ddd4j/kit/lang/)      |
| `crypto`  | 构造和复用 Hutool 密码运算对象，提供独立的 AES、SM4、HMAC 与 SM3 入口。字段策略、密钥配置和存储格式从 Data 模块追踪。[crypto 源码](src/main/java/io/ddd4j/kit/crypto/)        |
| `matcher` | 为已给定的字符串做模式匹配、模板变量提取、模式组合和精确度比较。HTTP 路由如何注册及路径是否免认证，由采用的 Web 组件决定。[matcher 源码](src/main/java/io/ddd4j/kit/matcher/) |
| `text`    | 固定文本、字符集名称、换行字节，以及查询和指标共用的字面量。改常量时查看消费方如何存储、比较或导出该值。[StrPool](src/main/java/io/ddd4j/kit/text/StrPool.java)               |
| `web`     | 客户端地址候选值解析、本机网络信息和单独的地域查询入口。请求来源是否可信，由消费方的代理配置与解析策略决定。[IpKit](src/main/java/io/ddd4j/kit/web/IpKit.java)                |

### lang 里的工具按什么问题定位

| 修改目标                 | 入口与行为                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          |
|--------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| JavaBean、Map 和批量对象 | `BeanKit` 负责同名转换和显式忽略规则，`MappingKit` 按业务名登记与查找目标类型，`ReflectKit` 提供父类泛型和字段检查。各消费方仍负责声明模型关系及识别允许写入的字段。[BeanKit](src/main/java/io/ddd4j/kit/lang/BeanKit.java) · [MappingKit](src/main/java/io/ddd4j/kit/lang/MappingKit.java) · [ReflectKit](src/main/java/io/ddd4j/kit/lang/ReflectKit.java)                                                                                                                                                                                                                                                         |
| JSON 与属性引用          | `JsonKit` 维护 Jackson 工厂、日期约定、失败返回及泛型类型构造。`SFunction` 让函数可序列化，`LambdaKit` 从方法引用提取实现类和属性名。查询或事件协议由调用方定义。[JsonKit](src/main/java/io/ddd4j/kit/lang/JsonKit.java) · [SFunction](src/main/java/io/ddd4j/kit/lang/SFunction.java) · [LambdaKit](src/main/java/io/ddd4j/kit/lang/LambdaKit.java)                                                                                                                                                                                                                                                                |
| 字符串、标量和空值       | `StrKit.isEmpty(String)` 会把字面值 `NULL` 视为空，`Object` 重载只处理 null 与空串，`hasText` 另行判断空白。`FunctionKit` 封装标量转换，例如 `TO_LONG` 对 null 返回 null，对其他类型按字符串转换。Core `Subject.getLoginIdAsLong` 沿用这一语义，身份与会话仍由 Subject 决定。`ObjKit` 沿用 Hutool 的对象工具。[StrKit](src/main/java/io/ddd4j/kit/lang/StrKit.java) · [FunctionKit](src/main/java/io/ddd4j/kit/lang/FunctionKit.java) · [ObjKit](src/main/java/io/ddd4j/kit/lang/ObjKit.java) · [Subject](../ddd4j-core/src/main/java/io/ddd4j/core/subject/Subject.java#L332)                                      |
| 集合、数组、Map 与流     | `CollKit` 提供数组和集合转换，例如数组入口产出可修改列表，null 数组按空列表返回。`ArrayKit` 提供数组转换、追加和排序，`MapKit` 提供 Map 的查询及构造入口，`StreamKit` 沿用 Hutool 的流工具。保留元素类型、顺序和空输入时的返回值。[CollKit](src/main/java/io/ddd4j/kit/lang/CollKit.java) · [ArrayKit](src/main/java/io/ddd4j/kit/lang/ArrayKit.java) · [MapKit](src/main/java/io/ddd4j/kit/lang/MapKit.java) · [StreamKit](src/main/java/io/ddd4j/kit/lang/StreamKit.java)                                                                                                                                         |
| 日期、时间、数值和数据量 | `DateKit` 处理月区间、时间边界、时间跨度和 Date 与 java.time 互转，`TimeKit` 沿用 Hutool LocalDateTime 工具。`ArithKit` 与 `NumKit` 提供精度、舍入、比较及汇总，`DataSizeKit` 沿用 Hutool 的数据量工具。修改时按调用者约定区分单位、时区和舍入方式。[DateKit](src/main/java/io/ddd4j/kit/lang/DateKit.java) · [TimeKit](src/main/java/io/ddd4j/kit/lang/TimeKit.java) · [ArithKit](src/main/java/io/ddd4j/kit/lang/ArithKit.java) · [NumKit](src/main/java/io/ddd4j/kit/lang/NumKit.java) · [DataSizeKit](src/main/java/io/ddd4j/kit/lang/DataSizeKit.java)                                                         |
| 序列号与线程工具         | `IdKit` 复用 Hutool 标识生成，并按配置复用自定义 Snowflake 实例。`ThreadKit` 当前仅继承 Hutool `ThreadUtil`，请求或事务上下文的传播由使用方处理。[IdKit](src/main/java/io/ddd4j/kit/lang/IdKit.java) · [ThreadKit](src/main/java/io/ddd4j/kit/lang/ThreadKit.java)                                                                                                                                                                                                                                                                                                                                                  |
| 图、排名和随机           | `GraphKit` 对 Guava 有向图做 DFS 后序收集，当前只记录已访问节点，无独立环检测。`RankKit` 在已排序的输入上编号，排名方式由 `RankSortTypeEnum` 决定。`LotteryKit` 提供带权重和额度回调的选择，`RandomKit` 继承 Hutool 随机工具。选择结果如何持久化、名次和额度如何用于业务，由上层持有。[GraphKit](src/main/java/io/ddd4j/kit/lang/GraphKit.java) · [RankKit](src/main/java/io/ddd4j/kit/lang/RankKit.java) · [RankSortTypeEnum](src/main/java/io/ddd4j/kit/lang/RankSortTypeEnum.java) · [LotteryKit](src/main/java/io/ddd4j/kit/lang/LotteryKit.java) · [RandomKit](src/main/java/io/ddd4j/kit/lang/RandomKit.java) |
| 独立格式及兼容工具       | `PinyinKit` 调 Pinyin4j 做拼音转换，`AppKit` 提供既有应用标识和配套字符串生成格式，`FastdfsKit` 生成既有文件访问 token。这里保留协议输入、字符编码和输出格式，应用签发、文件访问及租户管理仍由消费方接入。[PinyinKit](src/main/java/io/ddd4j/kit/lang/PinyinKit.java) · [AppKit](src/main/java/io/ddd4j/kit/lang/AppKit.java) · [FastdfsKit](src/main/java/io/ddd4j/kit/lang/FastdfsKit.java)                                                                                                                                                                                                                       |

## 一次查询如何跨过模型登记、请求绑定和底层查询

MyBatis-Plus `MybatisAggregateRepository.configureTypes` 从仓储确定的模型、持久化类型和查询类型建立映射。`MODEL_PO` 登记模型与
PO 的双向关系，存在查询类时登记 `MODEL_QUERY`，另以首字母小写的模型简名登记 `MODEL_NAME`。WebMVC
`AggregateControllerSupport.query` 从 `MappingKit.get` 解析模型及查询类型，调用 `BeanKit.ofMap` 把 Map 转成查询对象，再由自己的
`LegacyQueryBinder`
绑定公开过滤条件。映射缺失、类型不符和允许暴露的字段，在这些消费方处理。 [MyBatis-Plus 类型登记](../ddd4j-data/ddd4j-data-mybatisplus/src/main/java/io/ddd4j/data/mybatisplus/repository/MybatisAggregateRepository.java#L205) · [WebMVC 查询绑定](../ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/api/AggregateController.java#L281) · [过滤字段规则](../ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/api/LegacyQueryBinder.java)

```mermaid
flowchart LR
  P["MyBatis-Plus 仓储 configureTypes"] -->|登记模型、PO 和查询类型| M["MappingKit 业务映射表"]
  W["WebMVC AggregateControllerSupport.query"] -->|按模型名找查询类型| M
  W --> B["BeanKit.ofMap"]
  B --> Q["Java 查询对象"]
  W --> L["LegacyQueryBinder 绑定允许的字段"]
  L --> Q
```

应用还可以直接用 getter 构造富查询。`Query.addCondition` 把 getter 引用交给 `PropertyRef.domain`，它用
`LambdaKit.resolveType/resolve` 读取可序列化方法引用的实现类与方法名，然后带上 Core 定义的属性空间。到了 JPA，
`persistenceProperty(LambdaCondition)` 校验属性空间和类型，领域属性映射成 PO 属性，合法的持久化属性直接进入查询。若 getter
已解析成功、执行时列名仍错误，应看仓储与模型元数据的转换。Kit 的方法名处理不执行
SQL，也不决定某实体是否允许使用该属性。 [Query](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/Query.java#L1228) · [PropertyRef](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/PropertyRef.java) · [JPA 属性转换](../ddd4j-data/ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/impl/AbstractJpaAggregateRepository.java)

### 修改拷贝语义前要找到实际重载

- JPA 的 `save` 先用 `BeanKit.copy` 将聚合变为持久化对象，经 `EntityManager.persist` 新增，再用 `BeanKit.copy`
  从受管对象恢复模型。Kit 的基础 `copy` 忽略源 null，带忽略字段的重载使用另一份 `CopyOptions`。测试空值时应观察目标对象原有默认值是否保留。Map
  已经是 Map
  的入参也有专门分支。 [JPA 保存](../ddd4j-data/ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/impl/AbstractJpaAggregateRepository.java) · [JPA 对象转换](../ddd4j-data/ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/repository/impl/AbstractJpaAggregateRepository.java) · [BeanKit 拷贝](src/main/java/io/ddd4j/kit/lang/BeanKit.java#L49)
- `MappingKit` 的共享表按 `biz -> key -> value` 查找，同一业务名下同键后登记会覆盖。`convert` 按源对象的运行时类型选目标，再调用默认或传入的拷贝函数。
  `convertList`
  用首元素确定目标类型，空输入返回可修改的空列表。接口、代理类、继承或混合元素进入该路径时，先确认登记的实际键。 [MappingKit](src/main/java/io/ddd4j/kit/lang/MappingKit.java#L63)
- Spring Runtime 同名 `BeanKit` 将列名转换、列表拼接和一般空判断等兼容行为交给 Kit，Spring `BeanWrapper` 和 `BeanUtils`
  的属性绑定仍在框架模块。复用某方法前，对照 null、空集合、链式 setter
  与已存在目标对象在两边的结果。 [Spring BeanKit](../ddd4j-runtime/ddd4j-runtime-spring/src/main/java/io/ddd4j/spring/util/BeanKit.java) · [Spring 兼容用例](../ddd4j-runtime/ddd4j-runtime-spring/src/test/java/io/ddd4j/spring/util/SpringBeanUtilityCompatibilityTest.java)

## JSON 的默认行为和事件载荷之间如何交接

Kit 默认 Mapper 忽略未知属性、写出时省略 null，默认时区为 `Asia/Shanghai`。`LocalDate` 用年月日，`LocalDateTime` 用秒精度的兼容格式，
`Instant` 与 `Duration` 使用 ISO 文本。读取集合与 Map 时，`buildCollectionType` 和 `buildMapType` 保留目标元素类型。
`toJson` 对 String 原样返回，序列化失败返回空字符串。`toObject` 的解析失败返回
null。调用方若有严格的格式或失败处理，应使用自己的边界入口。 [JsonKit 默认 Mapper](src/main/java/io/ddd4j/kit/lang/JsonKit.java#L97) · [JsonKit 公共转换](src/main/java/io/ddd4j/kit/lang/JsonKit.java#L184)

MQ 的 `MqDomainEventPublisher` 使用默认序列化器把领域事件编码进 `DomainEventCarrier`。`JsonMQEventSerialization` 复制
`DEFAULT_OBJECT_MAPPER`，注册 `JavaTimeModule` 并禁用数字日期时间戳，按自己的消息契约输出。其编码失败抛
`IllegalStateException`，解码失败保留 null 返回。改 Kit 的默认 Mapper 时，应连这份副本的实际输出一起核对。若遇到历史事件存储载荷，先定位实际存储实现，例如
`JpaEventStore` 构建了独立的
`EventPayloadSerializer`。 [事件发布入口](../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/event/MqDomainEventPublisher.java#L146) · [MQ 序列化器](../ddd4j-mq/ddd4j-mq-core/src/main/java/io/ddd4j/mq/serialization/JsonMQEventSerialization.java#L54) · [JPA 事件存储](../ddd4j-data/ddd4j-data-event-store-jpa/src/main/java/io/ddd4j/data/event/store/jpa/JpaEventStore.java#L96)

WebMVC 的 `BaseWebConfig` 则把应用配置的日期、日期时间与时间格式交给 `buildObjectMapper` 生成新 Mapper。
`REDIS_OBJECT_MAPPER` 有独立的类型标记和属性可见性配置，例如 Core `Subject.getExtraAs(key, Class)` 经 `JsonKit.toType`
使用这条转换路径。使用 Redis 的缓存适配器仍需按自己的实现核对编码，不能从 Mapper
常量名推断连接使用了哪种格式。 [WebMVC 配置工厂](../ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/config/BaseWebConfig.java#L85) · [Subject 类型转换](../ddd4j-core/src/main/java/io/ddd4j/core/subject/Subject.java#L537) · [JsonKit 类型转换](src/main/java/io/ddd4j/kit/lang/JsonKit.java#L451)

## 加密、文本、网络与序列号的实际接入

**字段加密。** Data 层 `DefaultCryptoProvider` 根据配置选策略。`DefaultCryptoStrategy` 序列化字段、解码配置材料，通过
`SymmetricCryptoKit.getSymmetricCrypto/getHmac` 取得并复用密码运算对象，再处理密文或摘要格式和异常。独立的 `AESKit/SM4Kit`
提供固定模式的 Base64 密文往返，`HMACKit/SM3Kit`
返回十六进制摘要。更换策略、默认编码或对象复用键时，应从已有存储的值和配置反查读写路径，独立便利类的结果不能直接当作策略的线格式。 [Provider](../ddd4j-data/ddd4j-data-crypto/src/main/java/io/ddd4j/data/crypto/provider/DefaultCryptoProvider.java) · [策略](../ddd4j-data/ddd4j-data-crypto/src/main/java/io/ddd4j/data/crypto/strategy/DefaultCryptoStrategy.java) · [运算对象工厂](src/main/java/io/ddd4j/kit/crypto/SymmetricCryptoKit.java) · [AESKit](src/main/java/io/ddd4j/kit/crypto/AESKit.java) · [SM4Kit](src/main/java/io/ddd4j/kit/crypto/SM4Kit.java) · [HMACKit](src/main/java/io/ddd4j/kit/crypto/HMACKit.java) · [SM3Kit](src/main/java/io/ddd4j/kit/crypto/SM3Kit.java)

**共用字面量。** Core `PersistenceQueryScope` 用 `StrPool` 的运算符建立查询条件，Metrics 将 `StrPool.MS`
用作投影耗时直方图的单位。换行字节显式用
UTF-8。调整文本常量前，先定位消费方是在显示、做比较还是输出协议字段，尤其检查已经保存的条件、指标查询和不同平台的编码。 [查询运算符消费方](../ddd4j-core/src/main/java/io/ddd4j/core/cqrs/query/PersistenceQueryScope.java) · [投影指标消费方](../ddd4j-metrics/src/main/java/io/ddd4j/metrics/OpenTelemetryProjectionMetrics.java#L112) · [换行字节](src/main/java/io/ddd4j/kit/text/StrPool.java#L380)

**请求地址。** WebMVC 的 `MdcInterceptor` 从原生请求取得转发头与连接地址，交给 `IpKit.parseRemoteAddr`。异常日志的
`BaseExceptionHandler` 则经 `getRemoteAddr(Object)` 调用同一解析逻辑。该入口按顺序选择有效的 `X-Forwarded-For` 首段、
`X-Real-IP`、连接地址。它只解释传入值。Web 公共上下文从 `WebRequestContextFactory` 经 `DefaultClientIpResolver`
应用代理信任配置，两条链各有调用者。`IpKit`
的本机网络和地域查询方法是另外的入口，解析请求地址时不会调用地域服务。 [MDC 接入](../ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/MdcInterceptor.java#L43) · [异常日志](../ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/exception/BaseExceptionHandler.java#L96) · [公共请求上下文](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/WebRequestContextFactory.java) · [代理信任](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/DefaultClientIpResolver.java)

**路径匹配。** `PathMatcher` 接收模式与路径字符串。`AntPathMatcher` 支持单段通配、跨段 `**` 与 URI
模板变量，还提供变量提取、组合和模式排序。当前仓库的图谱查询与 Java 引用均未发现跨模块生产调用。Web Core 的
`PathWebAccessPolicy` 采用自己的精确匹配和末尾 `/**` 前缀规则。改 Ant 模式应从本包的契约及实际接入者核对，改默认公开路由应直接查看
Web
策略。 [PathMatcher](src/main/java/io/ddd4j/kit/matcher/PathMatcher.java) · [AntPathMatcher](src/main/java/io/ddd4j/kit/matcher/AntPathMatcher.java) · [Web 公共访问策略](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/auth/PathWebAccessPolicy.java#L67)

**序列号。** WebMVC 的 `DefaultSequenceConfiguration` 与 Data External 的 `GlobalSequence` 将应用选定的
workerId、dataCenterId 和时钟选项交给 `IdKit.getSnowflake`。Kit 以选项组合为键复用当前进程的生成器，JPA 默认策略与五种事件存储共用
`IdKit.nextSnowflakeId()`。主机地址末字节在 0 到 31 之间时沿用原节点号，越界时使用 Hutool 的默认生成器。节点 ID
的分配归宿主，单机生成或并发测试验证的是这一进程的行为。 [WebMVC 序列装配](../ddd4j-web/ddd4j-web-webmvc/src/main/java/io/ddd4j/web/webmvc/DefaultSequenceConfiguration.java) · [GlobalSequence](../ddd4j-data/ddd4j-data-external/src/main/java/io/ddd4j/data/external/sequence/GlobalSequence.java) · [JPA ID 策略](../ddd4j-data/ddd4j-data-jpa/src/main/java/io/ddd4j/data/jpa/id/SnowflakeIdStrategy.java)

## 修改公共工具时要保住的契约

1. 先定位具体调用点和重载，再判断应在 Kit 处理通用输入，还是在 ORM、HTTP、MQ 或认证适配器处理协议行为。同名工具保留各自已有的框架特定行为，只有确认语义相同的部分才共享。
2. 查边界输入与返回结果。空值、省略字段、空白、不可修改或可修改的空列表、泛型、时区、编码、异常和现有缓存或消息中的旧数据，都要用涉及的真实调用方复核。全局
   Mapper、共享映射表和复用的生成器还需考虑不同消费者是否会相互影响。
3. 增加通用能力前先看当前依赖和 Kit 已有实现。模块 POM 中已有的 JDK、Hutool、Jackson 和 Commons
   能满足需求时沿用对应能力。保留公共签名的库类型、作用域与宿主基线，避免把框架类型带进共用入口。

| 涉及的改动                       | 可对照的已有用例                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |
|----------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Bean 拷贝与忽略项、映射命名空间  | [BeanKitTest](src/test/java/io/ddd4j/kit/lang/BeanKitTest.java) · [BeanKitIgnoreFieldsContractTest](src/test/java/io/ddd4j/kit/lang/BeanKitIgnoreFieldsContractTest.java) · [MappingKitTest](src/test/java/io/ddd4j/kit/lang/MappingKitTest.java) · [WebMVC 聚合入口契约](../ddd4j-web/ddd4j-web-webmvc/src/test/java/io/ddd4j/web/webmvc/api/AggregateControllerContractTest.java)                                                                                                                                                                                                                                        |
| Lambda getter 解析与查询属性空间 | [LambdaKitContractTest](src/test/java/io/ddd4j/kit/lang/LambdaKitContractTest.java) · [JpaAggregateRepositoryTest](../ddd4j-data/ddd4j-data-jpa/src/test/java/io/ddd4j/data/jpa/JpaAggregateRepositoryTest.java)                                                                                                                                                                                                                                                                                                                                                                                                           |
| JSON 类型、时间及异常返回        | [JsonKitTypeContractTest](src/test/java/io/ddd4j/kit/lang/JsonKitTypeContractTest.java) · [JsonKitDateTimeContractTest](src/test/java/io/ddd4j/kit/lang/JsonKitDateTimeContractTest.java) · [JsonKitPublicContractTest](src/test/java/io/ddd4j/kit/lang/JsonKitPublicContractTest.java) · [MQ 事件序列化契约](../ddd4j-mq/ddd4j-mq-core/src/test/java/io/ddd4j/mq/serialization/JsonMQEventSerializationTest.java)                                                                                                                                                                                                         |
| 字符串、集合、字符集、序列号     | [StrKitTest](src/test/java/io/ddd4j/kit/lang/StrKitTest.java) · [CollKitTest](src/test/java/io/ddd4j/kit/lang/CollKitTest.java) · [StrPoolCharsetTest](src/test/java/io/ddd4j/kit/text/StrPoolCharsetTest.java) · [IdKitTest](src/test/java/io/ddd4j/kit/lang/IdKitTest.java)                                                                                                                                                                                                                                                                                                                                              |
| 地址、访问路径、加密接入         | [WebMVC 异常客户端地址](../ddd4j-web/ddd4j-web-webmvc/src/test/java/io/ddd4j/web/webmvc/exception/BaseExceptionHandlerAddressTest.java) · [Web 代理策略](../ddd4j-web/ddd4j-web-core/src/test/java/io/ddd4j/web/core/context/DefaultClientIpResolverTest.java) · [Web 路径策略](../ddd4j-web/ddd4j-web-core/src/test/java/io/ddd4j/web/core/auth/PathWebAccessPolicyTest.java) · [字段加密策略调用](../ddd4j-data/ddd4j-data-crypto/src/test/java/io/ddd4j/data/crypto/handler/Ddd4jFieldCryptoHandlerContractTest.java)。Web 路径策略和字段策略用例分别证明对应消费方的契约。验证本地模式或密文兼容仍需实际输入输出样本。 |

实现变更可从仓库根目录按受影响的契约选择用例。文档变更核对源码证据、链接和文档差异。

```sh
./mvnw -pl ddd4j-kit -am -Dtest=BeanKitIgnoreFieldsContractTest,MappingKitTest,LambdaKitContractTest,JsonKitDateTimeContractTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-kit -am verify
```
