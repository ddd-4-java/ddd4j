package io.ddd4j.sample.client.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 订单与成交快照的对外视图，不暴露领域事件和仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TradeOrderVO {
    private Long id;
    private String tenantId;
    private String orderNo;
    private String orderKind;
    private String fulfillmentMode;
    private Long shopId;
    private Long buyerId;
    private String orderState;
    private String fulfillmentState;
    private String refundState;
    private LocalDateTime placedTime;
    private LocalDateTime paidTime;
    private Long grossAmountCent;
    private Long merchantDiscountCent;
    private Long paidAmountCent;
    private Long createdBy;
    private LocalDateTime createdTime;
    private Long updatedBy;
    private LocalDateTime updatedTime;
    private Integer deleted;
    private List<TradeOrderItemVO> items;
}
