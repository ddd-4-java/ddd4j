package io.ddd4j.sample.domain.goods.exception;

/**
 * 加锁后发现商品或规格已被其他操作修改，调用方需要重新读取再编辑。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class GoodsStateConflict extends RuntimeException {
    /**
     * 提示调用方重新加载完整的商品聚合。
     */
    public GoodsStateConflict() {
        super("商品已变更，请重新读取");
    }
}
