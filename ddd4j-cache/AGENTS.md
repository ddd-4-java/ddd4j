# ddd4j-cache：缓存能力、命名注册与资源所有权

## 为什么缓存需要独立成模块

DDD4J 的不同宿主需要共享读写接口，同时保留对缓存位置和一致性要求的选择。天气查询可以在未命中时回源，HTTP
幂等必须以原子条件写入争抢同一个操作，许可证校验需要复用查验材料。它们各自定义键、写入时机、失效条件和失败后的业务处理。缓存模块负责把这些操作交给实际后端，并让宿主可以按业务名装配实例。 [Core 缓存契约](../ddd4j-core/src/main/java/io/ddd4j/core/cache/) · [CacheKit](src/main/java/io/ddd4j/cache/CacheKit.java)

| 维护问题                                         | 职责所在                                                                                                                                         |
|--------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------|
| 所有缓存实现应共同提供哪些操作                   | `ddd4j-core/cache` 定义 `Cache`、`CacheManager`、`CacheConfig` 等契约。条件写入、计数/库存及锁分别以 `CasCache`、`AtomicCache`、`CacheLock` 表达 |
| 一个业务名如何找到后端，操作如何映射到底层客户端 | 本模块的 `CacheKit` 负责命名注册与分派，具体适配器负责键编码、序列化、过期、条件更新和原生返回值                                                 |
| 何时建缓存、用哪个库或连接、什么时候关闭         | 应用或 Runtime 装配。远端适配器从构造参数取得已创建的客户端或命令对象，创建连接的一方管理其生命周期                                              |
| 哪个请求可重试、缓存命中后仍需做什么校验         | 消费方决定。Web 确定幂等作用域和请求完成时机，天气组件决定如何回源，许可证组件验证证书                                                           |

各线使用各自的 JDK 和客户端版本。模块以一个 JAR 提供适配器，依赖 Core 和 Kit，Caffeine 为默认且随模块引入的后端。Guava、Hutool
Cache、Jedis、Lettuce、Redisson、XMemcached 与 JetCache core 在本模块 POM
声明为可选依赖。使用这些适配器的宿主应在自己的依赖与装配中明确选择客户端。修改默认后端或公共入口时，基础调用路径应能在只有默认后端的消费工程中初始化。 [模块 POM](pom.xml) · [分支依赖约定](../AGENTS.md#6-三线兼容与依赖维护)

## CacheKit 管的是注册关系，缓存实例管的是条目

`CacheKit` 是按类加载器共享的静态门面。`biz` 在普通表 `caches` 和加载表 `loadingCaches` 中选定一个实例，`key`
由该实例解释。两个宿主如果共享 `CacheKit` 类，就共享注册表和默认本地类型。以 Redis 为例，适配器通常用 `CacheConfig.name`
生成远端前缀，`register(biz, cache)` 的 `biz` 只是门面查找用的名称。排查跨实例命中问题时，要同时确认有效实例、原生键前缀或
JetCache
area，以及调用方提供的条目键。 [CacheKit](src/main/java/io/ddd4j/cache/CacheKit.java) · [Jedis 的键构造](src/main/java/io/ddd4j/cache/jedis/JedisCache.java#L137) · [JetCache 配置转换](src/main/java/io/ddd4j/cache/jetcache/config/CacheConfigConverter.java#L47)

| 入口                                    | 作用与边界                                                                                                                                         |
|-----------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------|
| `build`、`register`                     | 前者按指定或默认本地类型创建实例，后者接收已构造的实例。二者都替换普通表的同名注册。修改默认类型影响随后按默认配置创建的实例                       |
| `buildWithLoader`、`registerLoading`    | 写加载表。内建 builder 固定通过 `CaffeineCache.createLoading` 安装 loader。外部加载实例由调用方提供                                                |
| `get(biz,key)`                          | 普通注册存在时调用 `getIfPresent`。即使条目未命中，仍以该结果返回。同名普通注册缺失才会从加载表取实例并调用 `get(key)`，加载异常记录后按未命中返回 |
| `get(biz,key,mapping)`、`put`、`exists` | 优先使用普通注册，其次使用加载注册。mapping 交给有效实例，后端决定加载机制。`exists` 只查已有值，未注册的普通读写表现为空值或无操作                |
| `refresh`                               | 优先刷新同名加载实例，缺少时再找普通实例。测试刷新路径时要区分它和读路径的选择顺序                                                                 |
| `unregister`、`invalidateAll`           | 按名注销会移除两张表的同名记录。全量失效则调用当前实例的方法，效果取决于后端。注销这个名字本身不清数据、不关闭外部连接                             |

### 创建和关闭必须配对到实例

Dropwizard 普通交易样例在 `Managed.start` 调用 `buildLocalIfAbsent`，并保留返回值。这个方法在普通表上用 `computeIfAbsent`
，已有普通注册或发现同名加载注册时返回 `null`，用以表示借用。`Managed.stop` 将持有的实例传给 `unregisterLocalIfOwned`
。只有普通表当前值与该实例是同一个对象时才移除。新实例替换后，旧持有者退出时会保留新实例。同名加载注册始终由其自己的注册者管理。普通表和加载表分别维护，增加跨表并发写入时应检查两张表的可见性。 [CacheKit 所有权入口](src/main/java/io/ddd4j/cache/CacheKit.java#L175) · [Dropwizard 样例的 Managed](../ddd4j-samples/ddd4j-sample-dropwizard/src/main/java/io/ddd4j/sample/dropwizard/DropwizardOrderApplication.java#L75)

Guice 的 `GuiceCacheModule.configure` 是另一条装配路径。它设置静态默认类型，依次处理按秒创建、自定义
builder、外部注册。后面的同名普通注册可以覆盖前面的注册，模块自身没有成对的退出钩子。调查多个 Injector
的相互影响时，应沿这些注册写入追踪当前实例。 [GuiceCacheModule](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-runtime/ddd4j-runtime-guice/src/main/java/io/ddd4j/guice/module/GuiceCacheModule.java#L107)

## 选后端要看操作、失效方式和数据位置

`Cache.compareAndSet` 是基础接口上的可选乐观更新，既有按值匹配的重载，也有根据当前值计算并写回的重载。
`CacheKit.putIfAbsent/replace/removeIf` 则明确检查 `CasCache`，计数和库存检查 `AtomicCache`，加锁检查 `CacheLock`。有一个同名的
CAS
方法不足以通过这些能力检查。 [Cache](../ddd4j-core/src/main/java/io/ddd4j/core/cache/Cache.java) · [CasCache](../ddd4j-core/src/main/java/io/ddd4j/core/cache/CasCache.java) · [AtomicCache](../ddd4j-core/src/main/java/io/ddd4j/core/cache/AtomicCache.java) · [CacheLock](../ddd4j-core/src/main/java/io/ddd4j/core/cache/CacheLock.java)

计算型 CAS 的回调应能重复执行，Guava 等实现可能在竞争后再次调用。核对空值语义时要分别观察回调返回和存储结果。当前 Caffeine
将 `null` 交还给原生 `compute`，该键会被移除。Guava 收到 `null`
立即退出，保留原值。已有的本地对照用例覆盖成功写入与旧值读取。 [Caffeine 计算型 CAS](src/main/java/io/ddd4j/cache/local/CaffeineCache.java#L569) · [Guava 计算型 CAS](src/main/java/io/ddd4j/cache/local/GuavaCache.java#L204)

| 已有适配器 | 实际机制和更换时要检查的地方                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
|------------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Caffeine   | 默认进程内实现。把条件写入和删除交给 `asMap()`，计算型 CAS 用 `compute`，支持 `CasCache` 与 `AtomicCache`。加载实例由 Caffeine `LoadingCache` 驱动。过期、最大条目数、刷新等在构建时配置，逐键 `expire` 和 `persist` 当前返回 `false`，`getExpire` 返回 `-3`。[源码](src/main/java/io/ddd4j/cache/local/CaffeineCache.java)                                                                                                                                                                                                                                                                                                                                             |
| Guava      | 进程内实现，支持容量、写后过期和访问后过期。计算型 `compareAndSet` 使用 `putIfAbsent/replace` 竞争重试，成功路径与 Caffeine 可做对照。此实现使用基础 `Cache` SPI，不能注册成 Web 幂等所需的 `CasCache`。[源码](src/main/java/io/ddd4j/cache/local/GuavaCache.java)                                                                                                                                                                                                                                                                                                                                                                                                      |
| Hutool     | 用 `TimedCache` 做普通读写与定期清理。创建时使用写后时长配置，非正数走 3600 秒回退。最大容量、刷新、条件写入等取决于此适配器实际支持的能力。[源码](src/main/java/io/ddd4j/cache/local/HutoolCache.java)                                                                                                                                                                                                                                                                                                                                                                                                                                                                 |
| Jedis      | 使用外部 `UnifiedJedis`。条件占用用 Redis SET NX，配置正 TTL 时初次占用会带 EX，条件替换和删除在 Lua 内比较存储值。支持 `CasCache`、`AtomicCache` 及逐键 TTL。当前条件替换脚本直接 SET，变更前要检查调用链对 TTL 的后续处理。[源码](src/main/java/io/ddd4j/cache/jedis/JedisCache.java)                                                                                                                                                                                                                                                                                                                                                                                 |
| Lettuce    | 使用外部同步 `RedisCommands<String,String>`。写后 TTL 在写值时设置，基础 `compareAndSet` 走 Lua。类声明实现 `Cache`，Web 幂等的 `CasCache` 前置检查会拒绝该实现。[源码](src/main/java/io/ddd4j/cache/lettuce/LettuceCache.java)                                                                                                                                                                                                                                                                                                                                                                                                                                         |
| Redisson   | 使用外部 `RedissonClient`。`RBucket` 实现条件写入与移除，计数使用原生原子类型或脚本，锁使用独立的原生锁操作。支持 `CasCache`、`AtomicCache`、`CacheLock` 和键级 TTL。检查锁时需观察取得和释放锁的线程与租期。[源码](src/main/java/io/ddd4j/cache/redisson/RedissonCache.java)                                                                                                                                                                                                                                                                                                                                                                                           |
| XMemcached | 使用外部 `MemcachedClient`，键由 `String.valueOf(key)` 产生，和上面的 Redis 前缀规则不同。用 `gets` 返回的版本执行 `cas`，支持基础接口的版本 CAS。清理时指定条目键，全局失效入口只记录提示。[源码](src/main/java/io/ddd4j/cache/memcached/MemcachedCache.java)                                                                                                                                                                                                                                                                                                                                                                                                          |
| JetCache   | 额外实现 Core `CacheManager`。`JetCacheCacheManager` 按 name 复用包装实例，用 `CacheConfigConverter` 把配置中的名字、area、LOCAL/REMOTE/BOTH、正 TTL、localLimit 与 syncLocal 交给原生管理器，再用 `JetCacheAdapter` 实现基础读写。当前 `getOrCreateLoadingCache` 走同一张实例表，入参 loader 未被安装。可沿 `JetCacheAdapter.get(key,mapping)` 使用原生 `computeIfAbsent`。若要通过 `CacheKit` 访问，仍需显式注册。[管理器](src/main/java/io/ddd4j/cache/jetcache/adapter/JetCacheCacheManager.java) · [适配器](src/main/java/io/ddd4j/cache/jetcache/adapter/JetCacheAdapter.java) · [转换器](src/main/java/io/ddd4j/cache/jetcache/config/CacheConfigConverter.java) |

维护远端读写时，把原生地址与命名空间、键类型、存储值和 TTL 一起纳入核对。Jedis、Lettuce、Redisson
以配置名构造键前缀，类型信息由构造参数或对象映射器提供。条件比较可能针对编码后的字符串，修改 ObjectMapper
或值结构时应检查既有缓存内容能否继续读、比、删。批量删除也有实际边界，当前三个 Redis 适配器的无参 `invalidateAll`
不执行服务端清空，JetCache
对该入口会尝试关闭原生实例。 [Jedis](src/main/java/io/ddd4j/cache/jedis/JedisCache.java#L253) · [Lettuce](src/main/java/io/ddd4j/cache/lettuce/LettuceCache.java#L228) · [Redisson](src/main/java/io/ddd4j/cache/redisson/RedissonCache.java#L248) · [JetCache](src/main/java/io/ddd4j/cache/jetcache/adapter/JetCacheAdapter.java#L194)

## 真实消费链一：同一个 HTTP 操作只能由当前持有者完成

`WebIdempotencyLifecycle.open` 先处理应用自己的幂等策略和空键，再用租户、方法、路径、幂等键生成条目键。
`CacheIdempotencyGuard.acquireLease` 检查配置的业务名已注册且实例实现 `CasCache`，用带 UUID 的 `PROCESSING` 值占用。占用失败由
Web 层翻译为冲突。最终响应成功时，Web 层发起条件替换为 `COMPLETED`
。失败时条件删除。二者都以本次租约的值为期望值，旧请求的结束回调不能更新或删除新请求的记录。 [WebIdempotencyLifecycle](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/idempotency/WebIdempotencyLifecycle.java#L89) · [CacheIdempotencyGuard](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/idempotency/CacheIdempotencyGuard.java#L121)

```mermaid
sequenceDiagram
    participant W as WebIdempotencyLifecycle
    participant G as CacheIdempotencyGuard
    participant C as CacheKit → CasCache
    W->>G: acquireLease(租户 + 方法 + 路径 + 幂等键, TTL)
    G->>C: putIfAbsent(key, PROCESSING + owner)
    alt 已占用
        C-->>G: false
        G-->>W: 空租约，Web 返回冲突
    else 当前请求赢得租约
        G->>C: expire(key, TTL)
        G-->>W: 返回携带 owner 的租约
        alt Web 确认成功
            W->>G: complete(lease)
            G->>C: replace(key, owner 值, COMPLETED)
            opt 替换成功
                G->>C: expire(key, TTL)
            end
        else Web 失败并关闭
            W->>G: release(lease)
            G->>C: removeIf(key, owner 值)
        end
    end
```

条件写与随后的 `expire` 是两步，Guard 不以 `expire` 的返回值判定占用是否成功。尤其 Caffeine 依靠创建时的实例级过期配置，传给
Guard 的单次 TTL 不会动态改变它。多个服务进程需共享幂等决定时，必须使用共同的后端与命名空间，并核实该实现足以完成这条链上的条件写与失效要求。宿主观察最终
HTTP
结果，缓存保存租约状态，付款是否允许重复确认仍由交易聚合决定。 [同步请求收尾](../ddd4j-web/ddd4j-web-core/src/main/java/io/ddd4j/web/core/context/SynchronousWebRequestSession.java) · [Caffeine 逐键 TTL](src/main/java/io/ddd4j/cache/local/CaffeineCache.java#L525) · [订单支付规则](../ddd4j-samples/ddd4j-sample-order-domain/AGENTS.md)

## 内存主体的模块归属

`InMemorySubject` 和 `InMemorySubjectProvider` 由 Core 提供。令牌索引和账号禁用状态由主体自身的进程内存储维护。修改登录、刷新、退出和请求主体时沿
Core 的实现追踪。[内存主体与请求作用域](../ddd4j-core/AGENTS.md#内存主体与请求作用域)

## 普通读写为何还要保留在调用方

- 外部天气查询按城市编码读取 `weather`。`WeatherTemplate.getWeather`
  在未命中时才请求供应商，只缓存非空结果。供应商访问、错误解释和回源时机留在此模板。 [WeatherTemplate](../ddd4j-data/ddd4j-data-external/src/main/java/io/ddd4j/data/external/weather/WeatherTemplate.java#L116)
- 许可证扩展由 `LicenseCache` 提供 `license` 注册及默认时长，`LicenseVerify`
  按签发主题和证书配置生成对应的键。命中时仍验证许可有效期和机器约束，未命中读取并验签，失效则删除相应条目。改变缓存时长只改变查验材料的复用方式，许可证规则仍由校验器执行。 [LicenseCache](../ddd4j-extensions/ddd4j-extension-license/src/main/java/io/ddd4j/extension/license/LicenseCache.java) · [LicenseVerify](../ddd4j-extensions/ddd4j-extension-license/src/main/java/io/ddd4j/extension/license/LicenseVerify.java#L170)

## 改哪条路径就核对哪条契约

| 修改范围           | 已有证据与观察点                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            |
|--------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 注册、替换、关闭   | 从 `concurrentBuildersReturnExactlyOneOwnedRegistration`、`releasingOldOwnerPreservesReplacementAndItsData`、`releasingOrdinaryCacheExposesAndBorrowsSameNameLoadingCache` 检查唯一持有者、保留新数据以及普通层撤销后的加载层可见性。[CacheKitTest](src/test/java/io/ddd4j/cache/CacheKitTest.java)                                                                                                                                                                                                                         |
| 本地条件更新或计数 | 区分基础 `compareAndSet`、`CasCache` 条件操作与 `AtomicCache`。前者已有 Caffeine 与 Guava 的当前值和更新结果对照，计数与库存用例在 Caffeine 自身。[LocalCacheCasParityTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-cache/src/test/java/io/ddd4j/cache/local/LocalCacheCasParityTest.java) · [CaffeineCacheTest](src/test/java/io/ddd4j/cache/local/CaffeineCacheTest.java)                                                                                                 |
| 远端数据与过期     | 默认映射器契约覆盖 Lettuce、Redisson、XMemcached 的空属性编码。Lettuce 使用真实 Redis 核对对象往返、写入 TTL、删除及前缀隔离，Testcontainers 无 Docker 时会跳过。涉及其他客户端或 Redis 条件命令时，验证实际采用的客户端和操作。[CacheDefaultMapperContractTest](https://github.com/ddd-4-java/ddd4j/blob/cf11a91eef4e05bfc99feffe2ddfbe409dc9be93/ddd4j-cache/src/test/java/io/ddd4j/cache/CacheDefaultMapperContractTest.java) · [LettuceCacheRedisTest](src/test/java/io/ddd4j/cache/lettuce/LettuceCacheRedisTest.java) |
| HTTP 幂等          | 检查未注册和能力不足、租约值匹配、重复占用、释放与过期。需要确认 HTTP 状态或线程收尾时，沿实际 Web 模块入口补证。[CacheIdempotencyGuardTest](../ddd4j-web/ddd4j-web-core/src/test/java/io/ddd4j/web/core/idempotency/CacheIdempotencyGuardTest.java)                                                                                                                                                                                                                                                                        |

纯文档调整核对链接、符号和主张是否仍与当前源码一致。实现变更需要验证时，从仓库根目录选取对应入口。缓存 CI
的容器用例由仓库工作流纳入。 [Verify 工作流](../.github/workflows/verify.yml#L258)

```sh
./mvnw -pl ddd4j-cache -am -Dtest=CacheKitTest,LocalCacheCasParityTest -Dsurefire.failIfNoSpecifiedTests=false test
./mvnw -pl ddd4j-cache -am -Dtest=LettuceCacheRedisTest -Dsurefire.failIfNoSpecifiedTests=false test
```
