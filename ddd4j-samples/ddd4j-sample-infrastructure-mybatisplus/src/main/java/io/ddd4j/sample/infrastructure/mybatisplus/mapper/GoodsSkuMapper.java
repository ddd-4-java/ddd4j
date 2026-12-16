package io.ddd4j.sample.infrastructure.mybatisplus.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import io.ddd4j.sample.infrastructure.mybatisplus.entity.GoodsSkuPO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * goods_sku 的租户内读写。租户条件由当前会话的拦截器补齐。
 *
 * @author <a href="https://github.com/partme-ai">PartMe.AI</a>
 * @since 2.0.x
 */
public interface GoodsSkuMapper extends BaseMapper<GoodsSkuPO> {

    /**
     * 一次读取当前页全部主记录的子项。
     *
     * @param ids 本批主记录的主键
     * @return 按父键和明细顺序排列的有效子项
     */
    List<GoodsSkuPO> children(@Param("ids") List<Long> ids);

    /**
     * 父行加锁后读取对应的最新规格，避免可重复读事务沿用先前查询的旧快照。
     *
     * @param tenant 当前租户
     * @param spuId  已锁定的商品主键
     * @return 当前商品已锁定的有效规格，仓储按规格主键顺序还原聚合
     */
    List<GoodsSkuPO> lockChildren(@Param("tenant") String tenant, @Param("spuId") Long spuId);

    /**
     * 更新指定商品下的单条有效规格。
     *
     * @param sku 包含租户、商品和规格主键的持久化对象
     * @return 影响行数
     */
    int updateSku(GoodsSkuPO sku);

    /**
     * 按所属商品标记规格已删除。
     *
     * @param tenant   当前租户
     * @param spuId    商品主键
     * @param id       规格主键，空值表示该商品的全部有效规格
     * @param operator 操作人
     * @return 影响行数
     */
    int removeSku(@Param("tenant") String tenant, @Param("spuId") Long spuId,
                  @Param("id") Long id, @Param("operator") long operator);
}
