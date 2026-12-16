package io.ddd4j.sample.client.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 订单成交明细的对外视图，不暴露领域事件和仓储。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class TradeOrderItemVO {
    private Long id;
    private String tenantId;
    private Long orderId;
    private Integer lineNo;
    private Long skuId;
    private String productNameSnapshot;
    private String skuNameSnapshot;
    private Long quantity;
    private Long unitPriceCent;
    private Long createdBy;
    private LocalDateTime createdTime;
    private Long updatedBy;
    private LocalDateTime updatedTime;
    private Integer deleted;
}
