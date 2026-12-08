package com.ruoyi.wms.service;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.ruoyi.common.core.constant.HttpStatus;
import com.ruoyi.common.core.constant.ServiceConstants;
import com.ruoyi.common.core.exception.ServiceException;
import com.ruoyi.common.core.exception.base.BaseException;
import com.ruoyi.common.core.utils.MapstructUtils;
import com.ruoyi.common.core.utils.StringUtils;
import com.ruoyi.common.mybatis.core.domain.BaseEntity;
import com.ruoyi.common.mybatis.core.page.PageQuery;
import com.ruoyi.common.mybatis.core.page.TableDataInfo;
import com.ruoyi.wms.domain.bo.MovementOrderBo;
import com.ruoyi.wms.domain.bo.MovementOrderDetailBo;
import com.ruoyi.wms.domain.entity.MovementOrder;
import com.ruoyi.wms.domain.entity.MovementOrderDetail;
import com.ruoyi.wms.domain.vo.MovementOrderDetailVo;
import com.ruoyi.wms.domain.vo.MovementOrderVo;
import com.ruoyi.wms.mapper.MovementOrderMapper;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.SerializationUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 移库单Service业务层处理
 *
 * @author zcc
 * @date 2024-08-09
 */
@RequiredArgsConstructor
@Service
public class MovementOrderService {

    private final MovementOrderMapper movementOrderMapper;
    private final MovementOrderDetailService movementOrderDetailService;
    private final InventoryService inventoryService;
    private final InventoryHistoryService inventoryHistoryService;


    /**
     * 查询移库单
     */
    public MovementOrderVo queryById(Long id) {
        MovementOrderVo movementOrderVo = movementOrderMapper.selectVoById(id);
        if (movementOrderVo == null) {
            throw new BaseException("移库单不存在");
        }
        movementOrderVo.setDetails(movementOrderDetailService.queryByMovementOrderId(id));
        return movementOrderVo;
    }

    /**
     * 查询移库单列表
     */
    public TableDataInfo<MovementOrderVo> queryPageList(MovementOrderBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<MovementOrder> lqw = buildQueryWrapper(bo);
        Page<MovementOrderVo> result = movementOrderMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    /**
     * 查询移库单列表
     */
    public List<MovementOrderVo> queryList(MovementOrderBo bo) {
        LambdaQueryWrapper<MovementOrder> lqw = buildQueryWrapper(bo);
        return movementOrderMapper.selectVoList(lqw);
    }

    private LambdaQueryWrapper<MovementOrder> buildQueryWrapper(MovementOrderBo bo) {
        Map<String, Object> params = bo.getParams();
        LambdaQueryWrapper<MovementOrder> lqw = Wrappers.lambdaQuery();
        lqw.eq(StringUtils.isNotBlank(bo.getOrderNo()), MovementOrder::getOrderNo, bo.getOrderNo());
        lqw.eq(bo.getSourceWarehouseId() != null, MovementOrder::getSourceWarehouseId, bo.getSourceWarehouseId());
        lqw.eq(bo.getTargetWarehouseId() != null, MovementOrder::getTargetWarehouseId, bo.getTargetWarehouseId());
        lqw.eq(bo.getOrderStatus() != null, MovementOrder::getOrderStatus, bo.getOrderStatus());
        lqw.eq(bo.getTotalQuantity() != null, MovementOrder::getTotalQuantity, bo.getTotalQuantity());
        lqw.orderByDesc(BaseEntity::getCreateTime);
        return lqw;
    }

    /**
     * 新增移库单
     */
    @Transactional
    public void insertByBo(MovementOrderBo bo) {
        // 1.校验移库单号唯一性
        validateMovementOrderNo(bo.getOrderNo());
        BigDecimal total = validateOrderDetails(bo);
        // 2.创建移库单：主键/审计/归属由服务端控制
        MovementOrder add = MapstructUtils.convert(bo, MovementOrder.class);
        add.setId(null);
        add.setOrderStatus(ServiceConstants.MovementOrderStatus.PENDING);
        add.setTotalQuantity(total);
        add.setCreateBy(null);
        add.setCreateTime(null);
        add.setUpdateBy(null);
        add.setUpdateTime(null);
        movementOrderMapper.insert(add);
        bo.setId(add.getId());
        // 3.创建移库单明细
        List<MovementOrderDetail> addDetailList = MapstructUtils.convert(bo.getDetails(), MovementOrderDetail.class);
        addDetailList.forEach(it -> {
            it.setId(null);
            it.setOrderId(add.getId());
            it.setCreateBy(null);
            it.setCreateTime(null);
            it.setUpdateBy(null);
            it.setUpdateTime(null);
        });
        movementOrderDetailService.saveDetails(addDetailList);
    }

    private void validateMovementOrderNo(String movementOrderNo) {
        LambdaQueryWrapper<MovementOrder> lambdaQueryWrapper = Wrappers.lambdaQuery();
        lambdaQueryWrapper.eq(MovementOrder::getOrderNo, movementOrderNo);
        if (movementOrderMapper.exists(lambdaQueryWrapper)) {
            throw new BaseException("移库单号重复，请手动修改");
        }
    }

    /**
     * 修改移库单
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateByBo(MovementOrderBo bo) {
        lockEditable(bo.getId());
        BigDecimal total = validateOrderDetails(bo);
        // 1.更新移库单；状态/审计/汇总由服务端控制
        MovementOrder update = MapstructUtils.convert(bo, MovementOrder.class);
        update.setId(bo.getId());
        update.setOrderStatus(null);
        update.setTotalQuantity(total);
        update.setCreateBy(null);
        update.setCreateTime(null);
        update.setUpdateBy(null);
        update.setUpdateTime(null);
        movementOrderMapper.updateById(update);
        // 2.保存移库单明细；明细必须属于当前订单
        List<MovementOrderDetail> detailList = MapstructUtils.convert(bo.getDetails(), MovementOrderDetail.class);
        detailList.forEach(it -> {
            if (it.getId() != null) {
                var dbDetail = movementOrderDetailService.queryById(it.getId());
                if (dbDetail == null || !bo.getId().equals(dbDetail.getOrderId())) {
                    throw new ServiceException("明细不属于当前移库单", HttpStatus.CONFLICT);
                }
            }
            it.setOrderId(bo.getId());
        });
        movementOrderDetailService.saveDetails(detailList);
    }

    /**
     * 删除移库单
     * @param id
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Long id) {
        MovementOrder existing = selectForUpdate(id);
        if (existing == null) {
            throw new BaseException("移库单不存在");
        }
        if (ServiceConstants.MovementOrderStatus.FINISH.equals(existing.getOrderStatus())) {
            throw new ServiceException("删除失败", HttpStatus.CONFLICT,
                "移库单【" + existing.getOrderNo() + "】已移库，无法删除！");
        }
        if (!ServiceConstants.MovementOrderStatus.PENDING.equals(existing.getOrderStatus())) {
            throw new ServiceException("删除失败", HttpStatus.CONFLICT, "移库单状态不允许删除");
        }
        var details = movementOrderDetailService.queryByMovementOrderId(id);
        if (!details.isEmpty()) {
            movementOrderDetailService.deleteByIds(
                details.stream().map(d -> d.getId()).collect(java.util.stream.Collectors.toList()));
        }
        movementOrderMapper.deleteById(id);
    }

    private MovementOrder selectForUpdate(Long id) {
        return movementOrderMapper.selectOne(
            Wrappers.<MovementOrder>lambdaQuery().eq(MovementOrder::getId, id).last("FOR UPDATE"));
    }

    private void validateIdBeforeDelete(Long id) {
        MovementOrderVo movementOrderVo = queryById(id);
        if (movementOrderVo == null) {
            throw new BaseException("移库单不存在");
        }
        if (ServiceConstants.MovementOrderStatus.FINISH.equals(movementOrderVo.getOrderStatus())) {
            throw new ServiceException("移库单【" + movementOrderVo.getOrderNo() + "】已移库，无法删除！");
        }
    }

    /**
     * 移库
     * @param bo
     */
    @Transactional(rollbackFor = Exception.class)
    public void move(MovementOrderBo bo) {


        // 1.校验商品明细不能为空！
        validateBeforeMove(bo);

        // 3.新建直接移库，或条件抢占已有 PENDING 单
        if (Objects.isNull(bo.getId())) {
            insertByBo(bo);
        } else {
            int claimed = claimFinish(bo.getId());
            if (claimed == 0) {
                MovementOrder current = selectForUpdate(bo.getId());
                if (current == null) {
                    throw new BaseException("移库单不存在");
                }
                if (ServiceConstants.MovementOrderStatus.FINISH.equals(current.getOrderStatus())) {
                    return; // 幂等：已完成
                }
                throw new ServiceException("移库失败", HttpStatus.CONFLICT,
                    "移库单【" + current.getOrderNo() + "】不是待移库状态");
            }
            MovementOrderVo existing = queryById(bo.getId());
            bo.setOrderNo(existing.getOrderNo());
            bo.setSourceWarehouseId(existing.getSourceWarehouseId());
            bo.setTargetWarehouseId(existing.getTargetWarehouseId());
            bo.setDetails(loadPersistedDetails(existing));
        }
        // 4.按全局固定顺序锁定涉及的已存在库存行（降低反向移库死锁概率）
        List<InventoryService.InventoryKey> keys = new ArrayList<>();
        bo.getDetails().forEach(detail -> {
            keys.add(new InventoryService.InventoryKey(
                detail.getSourceWarehouseId(), detail.getSkuId()));
            keys.add(new InventoryService.InventoryKey(
                detail.getTargetWarehouseId(), detail.getSkuId()));
        });
        inventoryService.lockExistingKeys(keys);

        // 5.更新库存Inventory：源仓只能扣未预占库存
        MovementOrderBo shipmentBo = getShipmentBo(bo);
        inventoryService.decreaseUnreserved(shipmentBo.getDetails());

        MovementOrderBo receiptBo = getReceiptBo(bo);
        inventoryService.add(receiptBo.getDetails());


        // 6.创建库存记录流水
        inventoryHistoryService.saveInventoryHistory(shipmentBo, ServiceConstants.InventoryHistoryOrderType.MOVEMENT,false);
        inventoryHistoryService.saveInventoryHistory(receiptBo, ServiceConstants.InventoryHistoryOrderType.MOVEMENT,true);
        markFinishDirect(bo.getId());
    }

    private MovementOrderBo getReceiptBo(MovementOrderBo bo) {

        MovementOrderBo receiptBo = SerializationUtils.clone(bo);
        receiptBo.getDetails().forEach(detail -> detail.setWarehouseId(detail.getTargetWarehouseId()));
        return receiptBo;
    }

    private MovementOrderBo getShipmentBo(MovementOrderBo bo) {
        MovementOrderBo shipmentBo = SerializationUtils.clone(bo);
        shipmentBo.getDetails().forEach(detail -> detail.setWarehouseId(detail.getSourceWarehouseId()));
        return shipmentBo;
    }

    private void lockEditable(Long id) {
        if (id == null) {
            return;
        }
        MovementOrder existing = movementOrderMapper.selectOne(
            Wrappers.<MovementOrder>lambdaQuery().eq(MovementOrder::getId, id).last("FOR UPDATE"));
        if (existing == null) {
            throw new BaseException("移库单不存在");
        }
        if (!ServiceConstants.MovementOrderStatus.PENDING.equals(existing.getOrderStatus())) {
            throw new ServiceException("修改失败", HttpStatus.CONFLICT,
                "移库单【" + existing.getOrderNo() + "】不是待移库状态，不能修改");
        }
    }

    private void markFinishDirect(Long id) {
        MovementOrder update = new MovementOrder();
        update.setId(id);
        update.setOrderStatus(ServiceConstants.MovementOrderStatus.FINISH);
        movementOrderMapper.updateById(update);
    }

    private int claimFinish(Long id) {
        return movementOrderMapper.update(null,
            Wrappers.<MovementOrder>lambdaUpdate()
                .eq(MovementOrder::getId, id)
                .eq(MovementOrder::getOrderStatus, ServiceConstants.MovementOrderStatus.PENDING)
                .set(MovementOrder::getOrderStatus, ServiceConstants.MovementOrderStatus.FINISH));
    }

    private List<MovementOrderDetailBo> loadPersistedDetails(MovementOrderVo order) {
        return order.getDetails().stream().map(detail -> {
            MovementOrderDetailBo d = new MovementOrderDetailBo();
            d.setId(detail.getId());
            d.setOrderId(order.getId());
            d.setSkuId(detail.getSkuId());
            d.setQuantity(detail.getQuantity());
            d.setAmount(detail.getAmount());
            d.setRemark(detail.getRemark());
            d.setSourceWarehouseId(detail.getSourceWarehouseId());
            d.setTargetWarehouseId(detail.getTargetWarehouseId());
            return d;
        }).toList();
    }

    private BigDecimal validateOrderDetails(MovementOrderBo bo) {
        if (bo.getSourceWarehouseId() == null || bo.getTargetWarehouseId() == null) {
            throw new ServiceException("源仓库/目标仓库不能为空", HttpStatus.BAD_REQUEST);
        }
        if (bo.getSourceWarehouseId().equals(bo.getTargetWarehouseId())) {
            throw new ServiceException("源仓库与目标仓库不能相同", HttpStatus.BAD_REQUEST);
        }
        if (CollUtil.isEmpty(bo.getDetails())) {
            throw new ServiceException("商品明细不能为空", HttpStatus.BAD_REQUEST);
        }
        Set<String> keys = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (MovementOrderDetailBo detail : bo.getDetails()) {
            if (detail.getSkuId() == null) {
                throw new ServiceException("明细缺少SKU", HttpStatus.BAD_REQUEST);
            }
            if (detail.getSourceWarehouseId() == null
                || !detail.getSourceWarehouseId().equals(bo.getSourceWarehouseId())
                || detail.getTargetWarehouseId() == null
                || !detail.getTargetWarehouseId().equals(bo.getTargetWarehouseId())) {
                throw new ServiceException("明细源仓/目标仓必须与表头一致", HttpStatus.BAD_REQUEST);
            }
            BigDecimal qty = detail.getQuantity();
            if (qty == null || qty.signum() <= 0) {
                throw new ServiceException("移库数量必须大于0", HttpStatus.BAD_REQUEST);
            }
            if (qty.stripTrailingZeros().scale() > 2
                || qty.compareTo(new BigDecimal("999999999999999999.99")) > 0) {
                throw new ServiceException("移库数量非法", HttpStatus.BAD_REQUEST);
            }
            String key = detail.getSourceWarehouseId() + ":" + detail.getTargetWarehouseId()
                + ":" + detail.getSkuId();
            if (!keys.add(key)) {
                throw new ServiceException("同一移库单存在重复明细", HttpStatus.BAD_REQUEST);
            }
            total = total.add(qty);
        }
        if (total.compareTo(new BigDecimal("99999999.99")) > 0) {
            throw new ServiceException("移库汇总数量超出表头字段范围", HttpStatus.BAD_REQUEST);
        }
        bo.setTotalQuantity(total);
        return total;
    }

    private void validateBeforeMove(MovementOrderBo bo) {
        if (CollUtil.isEmpty(bo.getDetails())) {
            throw new BaseException("商品明细不能为空！");
        }
    }
}
