package io.ddd4j.sample.infrastructure.mybatis.mapper;

import io.ddd4j.sample.infrastructure.mybatis.entity.TradeOrderItemPO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * trade_order_item 的租户内读写。租户由当前事务绑定。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface TradeOrderItemMapper {
    /**
     * 写入本次交易的业务行，回填 MySQL 生成的主键。
     *
     * @param row 当前租户待写入的业务行
     * @return 插入行数
     */
    @Insert("INSERT INTO trade_order_item (tenant_id, order_id, line_no, sku_id, product_name_snapshot, sku_name_snapshot, quantity,\n" +
                    "        unit_price_cent, created_by)\n" +
                    "VALUES (#{tenantId}, #{orderId}, #{lineNo}, #{skuId}, #{productNameSnapshot}, #{skuNameSnapshot},\n" +
                    "        #{quantity}, #{unitPriceCent}, #{createdBy})\n")
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insert(TradeOrderItemPO row);

    /**
     * 一次读取当前页全部主记录的子项。
     *
     * @param ids 本批主记录的主键
     * @return 按父键和明细顺序排列的有效子项
     */
    List<TradeOrderItemPO> children(@Param("ids") List<Long> ids);
}
