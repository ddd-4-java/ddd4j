package io.ddd4j.sample.domain.trade.exception;

/**
 * 当前租户已经使用了此商品、规格或订单业务键。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public final class DuplicateTradeKey extends RuntimeException {
    /**
     * 保留底层唯一键冲突的失败原因。
     *
     * @param cause 原始唯一键冲突
     */
    public DuplicateTradeKey(Throwable cause) {
        super("业务编号已存在", cause);
    }
}
