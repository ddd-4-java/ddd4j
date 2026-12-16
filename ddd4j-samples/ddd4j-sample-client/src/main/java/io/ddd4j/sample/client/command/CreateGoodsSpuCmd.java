package io.ddd4j.sample.client.command;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.ddd4j.core.cqrs.command.Command;
import lombok.Data;

import java.util.List;

/**
 * 上架一个指定门店可售的不限量套餐及其规格。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
public class CreateGoodsSpuCmd implements Command {
    /**
     * 从请求头取得并由宿主校验的商品所属租户。
     */
    @JsonIgnore
    private String tenantId;
    /**
     * 由 HTTP 路径提供的租户内商品编码。
     */
    @JsonIgnore
    private String spuCode;
    /**
     * 商品展示名称。
     */
    private String spuName;
    /**
     * 租户内的规格编码。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String skuCode;
    /**
     * 商品规格的展示名称。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String skuName;
    /**
     * 商品规格的销售价，单位为人民币分。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long salePriceCent;
    /**
     * 交易或商品适用的门店标识。
     */
    private Long shopId;

    /**
     * 多规格商品使用此列表，单规格仍可填写原有字段。
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private List<SkuInput> skus;
}
