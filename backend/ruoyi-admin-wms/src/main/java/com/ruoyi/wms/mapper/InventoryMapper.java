package com.ruoyi.wms.mapper;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ruoyi.common.mybatis.core.mapper.BaseMapperPlus;
import com.ruoyi.wms.domain.bo.InventoryBo;
import com.ruoyi.wms.domain.entity.Inventory;
import com.ruoyi.wms.domain.vo.InventoryVo;
import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;

/**
 * 库存Mapper接口
 *
 * 公共阶段提供原子增加/扣减/绝对值设置。
 * 预占相关 SQL 属于后续 S1-Core 专项。
 *
 * @author zcc
 * @date 2024-07-19
 */
public interface InventoryMapper extends BaseMapperPlus<Inventory, InventoryVo> {

    Page<InventoryVo> queryItemBoardList(Page<InventoryVo> page, @Param("bo") InventoryBo bo);

    Page<InventoryVo> queryWarehouseBoardList(Page<InventoryVo> page, @Param("bo") InventoryBo bo);

    /**
     * 原子增加库存；首次建行依赖 (sku_id, warehouse_id) 唯一索引。
     * @return 1=insert, 2=update（ODKU 行为），不作为唯一成功判断
     */
    int increase(@Param("skuId") Long skuId,
                 @Param("warehouseId") Long warehouseId,
                 @Param("quantity") BigDecimal quantity,
                 @Param("operator") String operator);

    /**
     * 预占：只增加 reserved_quantity，不改 quantity。
     * @return 1=成功，0=可用量不足
     */
    int reserve(@Param("skuId") Long skuId,
                @Param("warehouseId") Long warehouseId,
                @Param("quantity") BigDecimal quantity,
                @Param("operator") String operator);

    /**
     * 释放：只减少 reserved_quantity，不改 quantity。
     * @return 1=成功，0=预占不足
     */
    int release(@Param("skuId") Long skuId,
                @Param("warehouseId") Long warehouseId,
                @Param("quantity") BigDecimal quantity,
                @Param("operator") String operator);

    /**
     * 核销：同时减少 quantity 与 reserved_quantity。
     * @return 1=成功，0=库存/预占不足
     */
    int consume(@Param("skuId") Long skuId,
                @Param("warehouseId") Long warehouseId,
                @Param("quantity") BigDecimal quantity,
                @Param("operator") String operator);

    /**
     * 只扣未预占库存（移库源仓）。
     * @return 1=成功，0=未预占库存不足
     */
    int decreaseUnreserved(@Param("skuId") Long skuId,
                           @Param("warehouseId") Long warehouseId,
                           @Param("quantity") BigDecimal quantity,
                           @Param("operator") String operator);

    /**
     * 盘库：在已锁定行的前提下设置绝对值。
     * @return 1=更新，0=数量未变化
     */
    int setQuantity(@Param("skuId") Long skuId,
                    @Param("warehouseId") Long warehouseId,
                    @Param("quantity") BigDecimal quantity,
                    @Param("operator") String operator);

    /**
     * 盘库首次建行：存在则 no-op，不存在则插入目标数量。
     * @return 1=插入，0=已存在
     */
    int ensureRow(@Param("skuId") Long skuId,
                  @Param("warehouseId") Long warehouseId,
                  @Param("quantity") BigDecimal quantity,
                  @Param("operator") String operator);

    Inventory selectByBusinessKey(@Param("skuId") Long skuId,
                                  @Param("warehouseId") Long warehouseId);

    Inventory selectByBusinessKeyForUpdate(@Param("skuId") Long skuId,
                                           @Param("warehouseId") Long warehouseId);
}
