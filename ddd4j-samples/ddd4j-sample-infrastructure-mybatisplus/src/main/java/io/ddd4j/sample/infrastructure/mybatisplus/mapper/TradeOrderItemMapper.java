package io.ddd4j.sample.infrastructure.mybatisplus.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.entity.TradeOrderItemPO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * trade_order_item 的租户内读写。租户条件由当前会话的拦截器补齐。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface TradeOrderItemMapper extends BaseMapper<TradeOrderItemPO> {

    /**
     * 一次读取当前页全部主记录的子项。
     *
     * @param ids 本批主记录的主键
     * @return 按父键和明细顺序排列的有效子项
     */
    List<TradeOrderItemPO> children(@Param("ids") List<Long> ids);
}
