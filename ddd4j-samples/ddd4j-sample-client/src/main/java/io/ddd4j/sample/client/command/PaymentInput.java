package io.ddd4j.sample.client.command;

import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.Getter;

import java.math.BigInteger;

/**
 * 支付请求只允许分值整数，不接受字符串或浮点值的隐式截断。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Getter
public class PaymentInput {
    private Long paidAmountCent;

    /**
     * 保留旧接口的整数边界检查。
     *
     * @param amount 未经类型转换的支付金额，单位为分
     */
    @JsonSetter("paidAmountCent")
    public void readAmount(Object amount) {
        if (!(amount instanceof Integer || amount instanceof Long || amount instanceof BigInteger)) {
            throw new IllegalArgumentException("支付金额须为分值整数");
        }
        paidAmountCent = new BigInteger(amount.toString()).longValueExact();
    }
}
