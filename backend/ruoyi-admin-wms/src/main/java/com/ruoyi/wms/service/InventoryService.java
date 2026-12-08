package com.ruoyi.wms.service;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.ruoyi.common.core.constant.HttpStatus;
import com.ruoyi.common.core.exception.ServiceException;
import com.ruoyi.common.mybatis.core.page.PageQuery;
import com.ruoyi.common.mybatis.core.page.TableDataInfo;
import com.ruoyi.common.satoken.utils.LoginHelper;
import com.ruoyi.wms.domain.bo.BaseOrderDetailBo;
import com.ruoyi.wms.domain.bo.CheckOrderDetailBo;
import com.ruoyi.wms.domain.bo.InventoryBo;
import com.ruoyi.wms.domain.entity.Inventory;
import com.ruoyi.wms.domain.vo.InventoryVo;
import com.ruoyi.wms.domain.vo.ItemSkuMapVo;
import com.ruoyi.wms.mapper.InventoryMapper;
import com.ruoyi.wms.mapper.ItemSkuMapper;
import com.ruoyi.wms.mapper.WarehouseMapper;
import jakarta.validation.constraints.NotEmpty;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 库存Service业务层处理
 *
 * 公共阶段：原子增加、原子扣减、盘库绝对值设置。
 * 预占（reserved）属于后续 S1-Core 专项，不在本轮实现。
 *
 * @author zcc
 * @date 2024-07-19
 */
@RequiredArgsConstructor
@Service
public class InventoryService extends ServiceImpl<InventoryMapper, Inventory> {

    private static final BigDecimal MAX_QUANTITY = new BigDecimal("999999999999999999.99");

    private final InventoryMapper inventoryMapper;
    private final ItemSkuService itemSkuService;
    private final ItemSkuMapper itemSkuMapper;
    private final WarehouseMapper warehouseMapper;
    private final InventoryReservationLogService reservationLogService;

    /**
     * 库存业务键：仓库 + SKU。
     */
    public record InventoryKey(Long warehouseId, Long skuId) {
    }

    /**
     * 查询库存
     */
    public InventoryVo queryById(Long id) {
        return inventoryMapper.selectVoById(id);
    }

    /**
     * 查询库存列表
     */
    public List<InventoryVo> queryList(InventoryBo bo) {
        LambdaQueryWrapper<Inventory> lqw = buildQueryWrapper(bo);
        List<InventoryVo> vos = inventoryMapper.selectVoList(lqw);
        if (CollUtil.isNotEmpty(vos)) {
            Set<Long> skuIds = vos.stream().map(InventoryVo::getSkuId).collect(Collectors.toSet());
            Map<Long, ItemSkuMapVo> itemSkuMap = itemSkuService.queryItemSkuMapVosByIds(skuIds);
            vos.forEach(it -> {
                ItemSkuMapVo itemSkuMapVo = itemSkuMap.get(it.getSkuId());
                it.setItemSku(itemSkuMapVo.getItemSku());
                it.setItem(itemSkuMapVo.getItem());
            });
        }
        return vos;
    }

    private LambdaQueryWrapper<Inventory> buildQueryWrapper(InventoryBo bo) {
        LambdaQueryWrapper<Inventory> wrapper = Wrappers.lambdaQuery();
        wrapper.eq(bo.getSkuId() != null, Inventory::getSkuId, bo.getSkuId());
        wrapper.eq(bo.getWarehouseId() != null, Inventory::getWarehouseId, bo.getWarehouseId());
        wrapper.eq(bo.getQuantity() != null, Inventory::getQuantity, bo.getQuantity());
        return wrapper;
    }

    /**
     * 直接库存新增：公共阶段停用。
     * 库存只能通过入库/盘库/移库单变更。
     */
    public void insertByBo(InventoryBo bo) {
        throw manualWriteDisabled();
    }

    /**
     * 直接库存修改：公共阶段停用。
     */
    public void updateByBo(InventoryBo bo) {
        throw manualWriteDisabled();
    }

    /**
     * 直接库存删除：公共阶段停用。
     */
    public void deleteByIds(Collection<Long> ids) {
        throw manualWriteDisabled();
    }

    private ServiceException manualWriteDisabled() {
        return new ServiceException("库存只能通过入库/盘库/移库单变更", HttpStatus.CONFLICT);
    }

    /**
     * 校验规格是否有库存
     */
    public boolean existsBySkuIds(@NotEmpty Collection<Long> skuIds) {
        LambdaQueryWrapper<Inventory> lqw = Wrappers.lambdaQuery();
        lqw.in(Inventory::getSkuId, skuIds);
        return inventoryMapper.exists(lqw);
    }

    public TableDataInfo<InventoryVo> queryWarehouseBoardList(InventoryBo bo, PageQuery pageQuery) {
        return TableDataInfo.build(inventoryMapper.queryWarehouseBoardList(pageQuery.build(), bo));
    }

    public TableDataInfo<InventoryVo> queryItemBoardList(InventoryBo bo, PageQuery pageQuery) {
        Page<InventoryVo> result = inventoryMapper.queryItemBoardList(pageQuery.build(), bo);
        return TableDataInfo.build(result);
    }

    /**
     * 盘库：设置库存绝对值。
     *
     * 语义：detail.quantity 是制单时的账面数量；detail.checkQuantity 是盘点目标值。
     * 目标值允许为 0；不允许负数/超精度。
     * 使用 SELECT ... FOR UPDATE 锁定当前行，账面数量不一致时拒绝，避免覆盖并发已提交的变化。
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateInventory(List<CheckOrderDetailBo> details) {
        if (CollUtil.isEmpty(details)) {
            throw new ServiceException("盘库明细不能为空", HttpStatus.BAD_REQUEST);
        }
        List<CheckOrderDetailBo> sorted = new ArrayList<>(details);
        Set<String> keys = new HashSet<>();
        for (CheckOrderDetailBo detail : sorted) {
            resolveCheckBusinessKey(detail);
            BigDecimal target = detail.getCheckQuantity();
            if (target == null) {
                throw new ServiceException("盘点数量不能为空", HttpStatus.BAD_REQUEST);
            }
            if (target.signum() < 0) {
                throw new ServiceException("盘点数量不能为负数", HttpStatus.BAD_REQUEST);
            }
            if (target.stripTrailingZeros().scale() > 2) {
                throw new ServiceException("盘点数量最多 2 位小数", HttpStatus.BAD_REQUEST);
            }
            if (target.compareTo(MAX_QUANTITY) > 0) {
                throw new ServiceException("盘点数量超出字段范围", HttpStatus.BAD_REQUEST);
            }
            assertInventoryRefs(detail.getSkuId(), detail.getWarehouseId());
            String key = detail.getWarehouseId() + ":" + detail.getSkuId();
            if (!keys.add(key)) {
                throw new ServiceException("同一盘库单存在重复的仓库+SKU明细", HttpStatus.BAD_REQUEST);
            }
        }
        sorted.sort(Comparator
            .comparing(CheckOrderDetailBo::getWarehouseId)
            .thenComparing(CheckOrderDetailBo::getSkuId));

        String operator = currentOperator();
        for (CheckOrderDetailBo detail : sorted) {
            BigDecimal expectedBefore = detail.getQuantity() == null
                ? BigDecimal.ZERO : detail.getQuantity();
            BigDecimal target = detail.getCheckQuantity();

            Inventory current = inventoryMapper.selectByBusinessKeyForUpdate(
                detail.getSkuId(), detail.getWarehouseId());

            if (current == null) {
                if (expectedBefore.signum() != 0) {
                    throw bookMismatch(detail, expectedBefore, BigDecimal.ZERO);
                }
                // 不依赖 ODKU/affected rows 区分“插入/已存在”：先确保空行，再按当前读判断
                inventoryMapper.ensureRow(
                    detail.getSkuId(), detail.getWarehouseId(), BigDecimal.ZERO, operator);
                current = inventoryMapper.selectByBusinessKeyForUpdate(
                    detail.getSkuId(), detail.getWarehouseId());
                if (current == null) {
                    throw new ServiceException("盘库库存行创建失败", HttpStatus.CONFLICT);
                }
                if (current.getQuantity().compareTo(BigDecimal.ZERO) != 0) {
                    throw bookMismatch(detail, BigDecimal.ZERO, current.getQuantity());
                }
                if (target.compareTo(current.getReservedQuantity()) < 0) {
                    throw new ServiceException("盘点数量不能低于预占数量", HttpStatus.CONFLICT);
                }
                if (current.getQuantity().compareTo(target) != 0) {
                    int rows = inventoryMapper.setQuantity(
                        detail.getSkuId(), detail.getWarehouseId(), target, operator);
                    if (rows != 1) {
                        current = inventoryMapper.selectByBusinessKeyForUpdate(
                            detail.getSkuId(), detail.getWarehouseId());
                        if (current == null || current.getQuantity().compareTo(target) != 0) {
                            throw new ServiceException("盘库库存更新失败", HttpStatus.CONFLICT);
                        }
                    }
                }
            } else {
                if (current.getQuantity().compareTo(expectedBefore) != 0) {
                    throw bookMismatch(detail, expectedBefore, current.getQuantity());
                }
                if (target.compareTo(current.getReservedQuantity()) < 0) {
                    throw new ServiceException("盘点数量不能低于预占数量", HttpStatus.CONFLICT);
                }
                if (current.getQuantity().compareTo(target) != 0) {
                    int rows = inventoryMapper.setQuantity(
                        detail.getSkuId(), detail.getWarehouseId(), target, operator);
                    if (rows != 1) {
                        current = inventoryMapper.selectByBusinessKeyForUpdate(
                            detail.getSkuId(), detail.getWarehouseId());
                        if (current == null || current.getQuantity().compareTo(target) != 0) {
                            throw new ServiceException("盘库库存更新失败", HttpStatus.CONFLICT);
                        }
                    }
                }
            }
            detail.setBeforeQuantity(expectedBefore);
            detail.setAfterQuantity(target);
        }
    }

    private void resolveCheckBusinessKey(CheckOrderDetailBo detail) {
        if (detail.getInventoryId() != null) {
            Inventory inventory = inventoryMapper.selectById(detail.getInventoryId());
            if (inventory == null) {
                throw new ServiceException("盘点明细关联的库存不存在", HttpStatus.CONFLICT);
            }
            if (detail.getSkuId() != null && !detail.getSkuId().equals(inventory.getSkuId())) {
                throw new ServiceException("盘点明细 SKU 与 inventoryId 不一致",
                    HttpStatus.BAD_REQUEST);
            }
            if (detail.getWarehouseId() != null
                && !detail.getWarehouseId().equals(inventory.getWarehouseId())) {
                throw new ServiceException("盘点明细仓库与 inventoryId 不一致",
                    HttpStatus.BAD_REQUEST);
            }
            detail.setSkuId(inventory.getSkuId());
            detail.setWarehouseId(inventory.getWarehouseId());
            return;
        }
        if (detail.getSkuId() == null || detail.getWarehouseId() == null) {
            throw new ServiceException("盘点明细缺少SKU/仓库", HttpStatus.BAD_REQUEST);
        }
    }

    private ServiceException bookMismatch(CheckOrderDetailBo detail,
                                          BigDecimal expected,
                                          BigDecimal actual) {
        String itemName = "SKU " + detail.getSkuId();
        try {
            ItemSkuMapVo mapVo = itemSkuService.queryItemSkuMapVo(detail.getSkuId());
            if (mapVo != null && mapVo.getItem() != null && mapVo.getItemSku() != null) {
                itemName = mapVo.getItem().getItemName()
                    + "（" + mapVo.getItemSku().getSkuName() + "）";
            }
        } catch (Exception ignored) {
            // 错误信息增强失败不影响业务异常
        }
        return new ServiceException(
            "账面库存不匹配：" + itemName,
            HttpStatus.CONFLICT,
            "填写账面库存：" + expected + " 实际账面库存：" + actual);
    }

    /**
     * 原子增加库存。首次建行依赖 (sku_id, warehouse_id) 唯一索引 + ON DUPLICATE KEY UPDATE。
     */
    @Transactional(rollbackFor = Exception.class)
    public void add(List<? extends BaseOrderDetailBo> details) {
        List<BaseOrderDetailBo> sorted = validateAndSort(details);
        String operator = currentOperator();
        for (BaseOrderDetailBo detail : sorted) {
            int rows = inventoryMapper.increase(
                detail.getSkuId(), detail.getWarehouseId(), detail.getQuantity(), operator);
            // ODKU: 1=insert, 2=update；只要求成功，不机械要求 ==1
            if (rows <= 0) {
                throw new ServiceException("库存增加失败", HttpStatus.CONFLICT);
            }
            Inventory after = inventoryMapper.selectByBusinessKey(
                detail.getSkuId(), detail.getWarehouseId());
            if (after == null || after.getQuantity() == null) {
                throw new ServiceException("库存增加后读取失败", HttpStatus.CONFLICT);
            }
            detail.setBeforeQuantity(after.getQuantity().subtract(detail.getQuantity()));
            detail.setAfterQuantity(after.getQuantity());
        }
    }

    /**
     * 按固定全局顺序锁定涉及的库存行（仅锁定已存在的行）。
     * 用于移库：先锁全部已存在行，再执行扣减/增加，降低反向移库死锁概率。
     */
    public void lockExistingKeys(Collection<InventoryKey> keys) {
        if (CollUtil.isEmpty(keys)) {
            return;
        }
        List<InventoryKey> sorted = keys.stream()
            .filter(k -> k != null && k.warehouseId() != null && k.skuId() != null)
            .distinct()
            .sorted(Comparator.comparing(InventoryKey::warehouseId)
                .thenComparing(InventoryKey::skuId))
            .toList();
        for (InventoryKey key : sorted) {
            inventoryMapper.selectByBusinessKeyForUpdate(key.skuId(), key.warehouseId());
        }
    }

    private List<BaseOrderDetailBo> validateAndSort(
        Collection<? extends BaseOrderDetailBo> details) {
        if (CollUtil.isEmpty(details)) {
            throw new ServiceException("商品明细不能为空", HttpStatus.BAD_REQUEST);
        }
        List<BaseOrderDetailBo> sorted = new ArrayList<>(details);
        Set<String> keys = new HashSet<>();
        for (BaseOrderDetailBo detail : sorted) {
            if (detail.getSkuId() == null || detail.getWarehouseId() == null) {
                throw new ServiceException("明细缺少SKU或仓库", HttpStatus.BAD_REQUEST);
            }
            BigDecimal qty = detail.getQuantity();
            if (qty == null) {
                throw new ServiceException("数量不能为空", HttpStatus.BAD_REQUEST);
            }
            if (qty.signum() <= 0) {
                throw new ServiceException("出入库/移库数量必须大于0", HttpStatus.BAD_REQUEST);
            }
            if (qty.stripTrailingZeros().scale() > 2) {
                throw new ServiceException("数量最多 2 位小数", HttpStatus.BAD_REQUEST);
            }
            if (qty.compareTo(MAX_QUANTITY) > 0) {
                throw new ServiceException("数量超出字段范围", HttpStatus.BAD_REQUEST);
            }
            assertInventoryRefs(detail.getSkuId(), detail.getWarehouseId());
            String key = detail.getWarehouseId() + ":" + detail.getSkuId();
            if (!keys.add(key)) {
                throw new ServiceException("同一单据存在重复的仓库+SKU明细", HttpStatus.BAD_REQUEST);
            }
        }
        sorted.sort(Comparator
            .comparing(BaseOrderDetailBo::getWarehouseId)
            .thenComparing(BaseOrderDetailBo::getSkuId));
        return sorted;
    }

    /**
     * 预占：增加 reserved_quantity，不改实物库存；同一订单明细的预占日志唯一。
     */
    @Transactional(rollbackFor = Exception.class)
    public void reserve(List<? extends BaseOrderDetailBo> details, Long orderId, String orderNo) {
        List<BaseOrderDetailBo> sorted = validateAndSort(details);
        String operator = currentOperator();
        for (BaseOrderDetailBo detail : sorted) {
            if (detail.getId() == null) {
                throw new ServiceException("预占明细缺少明细ID", HttpStatus.CONFLICT);
            }
            int rows = inventoryMapper.reserve(
                detail.getSkuId(), detail.getWarehouseId(), detail.getQuantity(), operator);
            if (rows != 1) {
                throw insufficientAvailable(detail);
            }
            Inventory after = inventoryMapper.selectByBusinessKey(
                detail.getSkuId(), detail.getWarehouseId());
            BigDecimal before = after.getReservedQuantity().subtract(detail.getQuantity());
            reservationLogService.log(orderId, orderNo, detail.getId(), detail.getSkuId(),
                detail.getWarehouseId(), InventoryReservationLogService.RESERVE,
                detail.getQuantity(), before, after.getReservedQuantity());
        }
    }

    /**
     * 释放：减少 reserved_quantity，不改实物库存；只能释放本单明细对应的预占。
     */
    @Transactional(rollbackFor = Exception.class)
    public void release(List<? extends BaseOrderDetailBo> details, Long orderId, String orderNo) {
        List<BaseOrderDetailBo> sorted = validateAndSort(details);
        String operator = currentOperator();
        for (BaseOrderDetailBo detail : sorted) {
            if (detail.getId() == null) {
                throw new ServiceException("释放明细缺少明细ID", HttpStatus.CONFLICT);
            }
            int rows = inventoryMapper.release(
                detail.getSkuId(), detail.getWarehouseId(), detail.getQuantity(), operator);
            if (rows != 1) {
                throw new ServiceException("预占释放失败", HttpStatus.CONFLICT,
                    "SKU " + detail.getSkuId() + " 仓库 " + detail.getWarehouseId()
                        + " 预占数量不足");
            }
            Inventory after = inventoryMapper.selectByBusinessKey(
                detail.getSkuId(), detail.getWarehouseId());
            BigDecimal before = after.getReservedQuantity().add(detail.getQuantity());
            reservationLogService.log(orderId, orderNo, detail.getId(), detail.getSkuId(),
                detail.getWarehouseId(), InventoryReservationLogService.RELEASE,
                detail.getQuantity(), before, after.getReservedQuantity());
        }
    }

    /**
     * 核销：同一事务内同时减少 quantity 与 reserved_quantity。
     */
    @Transactional(rollbackFor = Exception.class)
    public void consume(List<? extends BaseOrderDetailBo> details, Long orderId, String orderNo) {
        List<BaseOrderDetailBo> sorted = validateAndSort(details);
        String operator = currentOperator();
        for (BaseOrderDetailBo detail : sorted) {
            if (detail.getId() == null) {
                throw new ServiceException("核销明细缺少明细ID", HttpStatus.CONFLICT);
            }
            int rows = inventoryMapper.consume(
                detail.getSkuId(), detail.getWarehouseId(), detail.getQuantity(), operator);
            if (rows != 1) {
                throw insufficient(detail);
            }
            Inventory after = inventoryMapper.selectByBusinessKey(
                detail.getSkuId(), detail.getWarehouseId());
            BigDecimal reservedBefore = after.getReservedQuantity().add(detail.getQuantity());
            detail.setBeforeQuantity(after.getQuantity().add(detail.getQuantity()));
            detail.setAfterQuantity(after.getQuantity());
            reservationLogService.log(orderId, orderNo, detail.getId(), detail.getSkuId(),
                detail.getWarehouseId(), InventoryReservationLogService.CONSUME,
                detail.getQuantity(), reservedBefore, after.getReservedQuantity());
        }
    }

    /**
     * 移库源仓：只扣未预占库存，不改变 reserved_quantity。
     */
    @Transactional(rollbackFor = Exception.class)
    public void decreaseUnreserved(List<? extends BaseOrderDetailBo> details) {
        List<BaseOrderDetailBo> sorted = validateAndSort(details);
        String operator = currentOperator();
        for (BaseOrderDetailBo detail : sorted) {
            int rows = inventoryMapper.decreaseUnreserved(
                detail.getSkuId(), detail.getWarehouseId(), detail.getQuantity(), operator);
            if (rows != 1) {
                throw insufficient(detail);
            }
            Inventory after = inventoryMapper.selectByBusinessKey(
                detail.getSkuId(), detail.getWarehouseId());
            detail.setBeforeQuantity(after.getQuantity().add(detail.getQuantity()));
            detail.setAfterQuantity(after.getQuantity());
        }
    }

    private ServiceException insufficientAvailable(BaseOrderDetailBo detail) {
        String itemName = "SKU " + detail.getSkuId();
        try {
            ItemSkuMapVo mapVo = itemSkuService.queryItemSkuMapVo(detail.getSkuId());
            if (mapVo != null && mapVo.getItem() != null && mapVo.getItemSku() != null) {
                itemName = mapVo.getItem().getItemName()
                    + "（" + mapVo.getItemSku().getSkuName() + "）";
            }
        } catch (Exception ignored) {
            // 错误信息增强失败不影响业务异常
        }
        return new ServiceException("可用库存不足", HttpStatus.CONFLICT,
            itemName + "在仓库 " + detail.getWarehouseId() + " 可用库存不足");
    }

    private void assertInventoryRefs(Long skuId, Long warehouseId) {
        if (itemSkuMapper.selectById(skuId) == null) {
            throw new ServiceException("SKU不存在：" + skuId, HttpStatus.BAD_REQUEST);
        }
        if (warehouseMapper.selectById(warehouseId) == null) {
            throw new ServiceException("仓库不存在：" + warehouseId, HttpStatus.BAD_REQUEST);
        }
    }

    private ServiceException insufficient(BaseOrderDetailBo detail) {
        String itemName = "SKU " + detail.getSkuId();
        try {
            ItemSkuMapVo mapVo = itemSkuService.queryItemSkuMapVo(detail.getSkuId());
            if (mapVo != null && mapVo.getItem() != null && mapVo.getItemSku() != null) {
                itemName = mapVo.getItem().getItemName()
                    + "（" + mapVo.getItemSku().getSkuName() + "）";
            }
        } catch (Exception ignored) {
            // 错误信息增强失败不影响业务异常
        }
        return new ServiceException("库存不足", HttpStatus.CONFLICT,
            itemName + "在仓库 " + detail.getWarehouseId() + " 库存不足");
    }

    private String currentOperator() {
        try {
            String username = LoginHelper.getUsername();
            return username == null || username.isBlank() ? "system" : username;
        } catch (Exception ignored) {
            return "system";
        }
    }

    public boolean existsByWarehouseId(Long warehouseId) {
        LambdaQueryWrapper<Inventory> lqw = Wrappers.lambdaQuery();
        lqw.eq(Inventory::getWarehouseId, warehouseId);
        return inventoryMapper.exists(lqw);
    }
}
