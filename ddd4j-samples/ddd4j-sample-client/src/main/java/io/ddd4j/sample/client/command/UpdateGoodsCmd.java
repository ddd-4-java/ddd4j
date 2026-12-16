package io.ddd4j.sample.client.command;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 商品变更输入。各操作只读取自身允许修改的字段，不绑定实体。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
@Data
public class UpdateGoodsCmd {
    private String spuName;
    private Boolean onSale;
    private List<SkuInput> skus;
    private Map<String, Long> prices;
}
