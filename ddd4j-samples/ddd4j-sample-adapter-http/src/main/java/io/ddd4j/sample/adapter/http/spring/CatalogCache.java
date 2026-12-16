package io.ddd4j.sample.adapter.http.spring;

import io.ddd4j.cache.CacheKit;
import io.ddd4j.core.cache.Cache;
import io.ddd4j.sample.app.CatalogService;
import io.ddd4j.sample.domain.goods.model.GoodsSpu;
import io.ddd4j.sample.domain.goods.query.GoodsSpuQuery;
import io.ddd4j.web.core.idempotency.CacheIdempotencyGuard;

import java.util.Objects;
import java.util.UUID;

/**
 * 单个 WAR 的本地商品缓存。节点之间有共享写入时应切换到共享缓存和失效通知。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class CatalogCache implements AutoCloseable {
    private final String name = "goods-spu-" + UUID.randomUUID();
    private final Cache<String, Object> entries = CacheKit.buildLocalIfAbsent(name, 60L);
    private final String leaseName = CacheIdempotencyGuard.DEFAULT_CACHE_NAME + "-" + UUID.randomUUID();
    private final Cache<String, Object> leases = CacheKit.buildLocalIfAbsent(leaseName, 300L);

    /**
     * 使用租户长度区分包含分隔符的业务键。
     *
     * @param tenant 商品所属租户
     * @param code   租户内的商品编码
     */
    private static String key(String tenant, String code) {
        return tenant.length() + ":" + tenant + code;
    }

    /**
     * 同一上下文的请求复用租约，关闭某个 WAR 不影响其他实例。
     *
     * @return 使用当前应用独立缓存的幂等守卫
     */
    public CacheIdempotencyGuard idempotencyGuard() {
        return new CacheIdempotencyGuard(leaseName);
    }

    /**
     * 只缓存查询成功的不可变聚合。读穿与失效互斥，避免旧值在提交后重新写回。
     *
     * @param service 当前应用的交易服务
     * @param tenant  请求所属租户
     * @param code    商品编码
     * @return 已缓存或从仓储读取的商品
     */
    public synchronized GoodsSpu detail(CatalogService service, String tenant, String code) {
        String key = key(tenant, code);
        GoodsSpu value = CacheKit.get(name, key);
        if (Objects.isNull(value)) {
            value = service.goods(new GoodsSpuQuery(tenant, code));
            CacheKit.put(name, key, value);
        }
        return value;
    }

    /**
     * 应用服务返回时事务已经提交，失败路径保留原缓存。
     *
     * @param tenant 请求所属租户
     * @param code   商品编码
     */
    public synchronized void invalidate(String tenant, String code) {
        CacheKit.invalidate(name, key(tenant, code));
    }

    @Override
    public void close() {
        CacheKit.unregisterLocalIfOwned(name, entries);
        CacheKit.unregisterLocalIfOwned(leaseName, leases);
    }
}
