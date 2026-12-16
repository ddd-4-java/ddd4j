package io.ddd4j.sample.client.command;

import io.ddd4j.core.cqrs.command.Command;
import lombok.ToString;
import lombok.Value;

/**
 * 按租户和订单号确认已收款金额，金额单位为分。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Value
public class ConfirmTradePaymentCmd implements Command {
    /**
     * 业务所属租户标识。
     */
    String tenantId;
    /**
     * 租户内唯一的业务订单号。
     */
    String orderNo;
    /**
     * 已确认的实付金额，单位为人民币分。
     */
    Long paidAmountCent;
    /**
     * 请求键仅用于本次支付校验，禁止记录到日志。
     */
    @ToString.Exclude
    String idempotencyKey;
}
