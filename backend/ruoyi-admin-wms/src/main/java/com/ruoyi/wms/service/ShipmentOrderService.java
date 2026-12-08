package com.ruoyi.wms.service;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.lang.Assert;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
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
import com.ruoyi.wms.domain.bo.ShipmentOrderBo;
import com.ruoyi.wms.domain.bo.ShipmentOrderDetailBo;
import com.ruoyi.wms.domain.entity.ShipmentOrder;
import com.ruoyi.wms.domain.entity.ShipmentOrderDetail;
import com.ruoyi.wms.domain.vo.ShipmentOrderDetailVo;
import com.ruoyi.wms.domain.vo.ShipmentOrderVo;
import com.ruoyi.wms.mapper.ShipmentOrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 出库单Service业务层处理
 *
 * @author zcc
 * @date 2024-08-01
 */
@RequiredArgsConstructor
@Service
public class ShipmentOrderService {

    private final ShipmentOrderMapper shipmentOrderMapper;
    private final ShipmentOrderDetailService shipmentOrderDetailService;
    private final InventoryService inventoryService;
    private final InventoryHistoryService inventoryHistoryService;

    /**
     * 查询出库单
     */
    public ShipmentOrderVo queryById(Long id) {
        ShipmentOrderVo shipmentOrderVo = shipmentOrderMapper.selectVoById(id);
        if (shipmentOrderVo == null) {
            throw new BaseException("出库单不存在");
        }
        shipmentOrderVo.setDetails(shipmentOrderDetailService.queryByShipmentOrderId(shipmentOrderVo.getId()));
        return shipmentOrderVo;
    }

    /**
     * 查询出库单列表
     */
    public TableDataInfo<ShipmentOrderVo> queryPageList(ShipmentOrderBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<ShipmentOrder> lqw = buildQueryWrapper(bo);
        Page<ShipmentOrderVo> result = shipmentOrderMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    /**
     * 查询出库单列表
     */
    public List<ShipmentOrderVo> queryList(ShipmentOrderBo bo) {
        LambdaQueryWrapper<ShipmentOrder> lqw = buildQueryWrapper(bo);
        return shipmentOrderMapper.selectVoList(lqw);
    }

    private LambdaQueryWrapper<ShipmentOrder> buildQueryWrapper(ShipmentOrderBo bo) {
        Map<String, Object> params = bo.getParams();
        LambdaQueryWrapper<ShipmentOrder> lqw = Wrappers.lambdaQuery();
        lqw.eq(StringUtils.isNotBlank(bo.getOrderNo()), ShipmentOrder::getOrderNo, bo.getOrderNo());
        lqw.eq(bo.getOptType() != null, ShipmentOrder::getOptType, bo.getOptType());
        lqw.eq(bo.getMerchantId() != null, ShipmentOrder::getMerchantId, bo.getMerchantId());
        lqw.eq(bo.getTotalAmount() != null, ShipmentOrder::getTotalAmount, bo.getTotalAmount());
        lqw.eq(bo.getTotalQuantity() != null, ShipmentOrder::getTotalQuantity, bo.getTotalQuantity());
        lqw.eq(bo.getOrderStatus() != null, ShipmentOrder::getOrderStatus, bo.getOrderStatus());
        lqw.orderByDesc(BaseEntity::getCreateTime);
        return lqw;
    }

    /**
     * 新建出库单（PENDING；公共阶段不预占，S1-Core 在此追加预占）。
     */
    @Transactional(rollbackFor = Exception.class)
    public Long insertByBo(ShipmentOrderBo bo) {
        validateShipmentDetails(bo);
        // 校验出库单号唯一性（并发下由唯一索引兜底）
        validateShipmentOrderNo(bo.getOrderNo());
        // 创建出库单：主键/审计字段/明细归属全部由服务端控制
        ShipmentOrder add = MapstructUtils.convert(bo, ShipmentOrder.class);
        add.setId(null);
        add.setOrderStatus(ServiceConstants.ShipmentOrderStatus.PENDING);
        add.setTotalQuantity(bo.getTotalQuantity());
        add.setCreateBy(null);
        add.setCreateTime(null);
        add.setUpdateBy(null);
        add.setUpdateTime(null);
        try {
            shipmentOrderMapper.insert(add);
        } catch (DuplicateKeyException e) {
            throw new ServiceException("出库单号已存在", HttpStatus.CONFLICT);
        }
        bo.setId(add.getId());
        List<ShipmentOrderDetailBo> detailBoList = bo.getDetails();
        List<ShipmentOrderDetail> addDetailList = MapstructUtils.convert(detailBoList, ShipmentOrderDetail.class);
        addDetailList.forEach(it -> {
            it.setId(null);
            it.setOrderId(add.getId());
            it.setCreateBy(null);
            it.setCreateTime(null);
            it.setUpdateBy(null);
            it.setUpdateTime(null);
        });
        shipmentOrderDetailService.saveDetails(addDetailList);
        // 创建即预占：优先使用刚保存的实体（避免批量写入与随后查询的可见性差异）
        List<ShipmentOrderDetailBo> persisted = addDetailList.stream().map(it -> {
            ShipmentOrderDetailBo d = new ShipmentOrderDetailBo();
            d.setId(it.getId());
            d.setOrderId(add.getId());
            d.setSkuId(it.getSkuId());
            d.setWarehouseId(it.getWarehouseId());
            d.setQuantity(it.getQuantity());
            d.setAmount(it.getAmount());
            d.setRemark(it.getRemark());
            return d;
        }).toList();
        if (persisted.isEmpty() || persisted.stream().anyMatch(d -> d.getId() == null)) {
            persisted = loadPersistedDetails(queryById(add.getId()));
        }
        if (persisted.isEmpty()) {
            throw new ServiceException("出库单明细保存后不可见", HttpStatus.CONFLICT);
        }
        inventoryService.reserve(persisted, add.getId(), add.getOrderNo());
        return add.getId();
    }

    public void validateShipmentOrderNo(String shipmentOrderNo) {
        LambdaQueryWrapper<ShipmentOrder> lqw = Wrappers.lambdaQuery();
        lqw.eq(ShipmentOrder::getOrderNo, shipmentOrderNo);
        ShipmentOrder shipmentOrder = shipmentOrderMapper.selectOne(lqw);
        if (shipmentOrder != null) {
            throw new ServiceException("出库单号重复，请手动修改", HttpStatus.CONFLICT);
        }
    }

    /**
     * 普通编辑：仅 PENDING；公共阶段允许，S1-Core 将关闭。
     * 明细主键必须属于当前订单，禁止跨单覆盖。
     */
    /**
     * S1-Core：预占单禁止编辑，必须取消后重建。
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateByBo(ShipmentOrderBo bo) {
        throw new ServiceException("已预占，请取消后重新创建", HttpStatus.CONFLICT);
    }

    /**
     * 取消出库单：PENDING -> INVALID，保留记录；重复取消幂等。
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Long id) {
        // 先当前读锁行，取消/确认/编辑在同一行锁上串行
        ShipmentOrder existing = selectForUpdate(id);
        if (existing == null) {
            throw new BaseException("出库单不存在");
        }
        if (ServiceConstants.ShipmentOrderStatus.FINISH.equals(existing.getOrderStatus())) {
            throw new ServiceException("取消失败", HttpStatus.CONFLICT,
                "出库单【" + existing.getOrderNo() + "】已出库，无法取消！");
        }
        if (ServiceConstants.ShipmentOrderStatus.INVALID.equals(existing.getOrderStatus())) {
            return;
        }
        int rows = shipmentOrderMapper.update(null,
            Wrappers.<ShipmentOrder>lambdaUpdate()
                .eq(ShipmentOrder::getId, id)
                .eq(ShipmentOrder::getOrderStatus, ServiceConstants.ShipmentOrderStatus.PENDING)
                .set(ShipmentOrder::getOrderStatus, ServiceConstants.ShipmentOrderStatus.INVALID));
        if (rows != 1) {
            throw new ServiceException("取消失败", HttpStatus.CONFLICT, "出库单状态已变化，请刷新后重试");
        }
        // 释放本单全部预占；失败则回滚状态
        ShipmentOrderVo current = queryById(id);
        inventoryService.release(loadPersistedDetails(current), id, current.getOrderNo());
    }

    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long id) {
        deleteById(id);
    }

    private ShipmentOrder selectForUpdate(Long id) {
        return shipmentOrderMapper.selectOne(
            Wrappers.<ShipmentOrder>lambdaQuery().eq(ShipmentOrder::getId, id).last("FOR UPDATE"));
    }

    private void lockEditable(Long id) {
        if (id == null) {
            return;
        }
        ShipmentOrder existing = shipmentOrderMapper.selectOne(
            Wrappers.<ShipmentOrder>lambdaQuery().eq(ShipmentOrder::getId, id).last("FOR UPDATE"));
        if (existing == null) {
            throw new BaseException("出库单不存在");
        }
        if (!ServiceConstants.ShipmentOrderStatus.PENDING.equals(existing.getOrderStatus())) {
            throw new ServiceException("修改失败", HttpStatus.CONFLICT,
                "出库单【" + existing.getOrderNo() + "】不是待出库状态，不能修改");
        }
    }

    private int claimFinish(Long id) {
        return shipmentOrderMapper.update(null,
            Wrappers.<ShipmentOrder>lambdaUpdate()
                .eq(ShipmentOrder::getId, id)
                .eq(ShipmentOrder::getOrderStatus, ServiceConstants.ShipmentOrderStatus.PENDING)
                .set(ShipmentOrder::getOrderStatus, ServiceConstants.ShipmentOrderStatus.FINISH));
    }

    /**
     * 出库（兼容入口）：
     * - id 为空：直接出库（新建 + 扣减，同一事务）
     * - id 非空：确认已有单据；按数据库持久化明细执行，忽略客户端明细
     */
    @Transactional(rollbackFor = Exception.class)
    public void shipment(ShipmentOrderBo bo) {
        validateBeforeShipment(bo);
        if (Objects.isNull(bo.getId())) {
            // 直接出库：创建+预占+核销，同一事务
            Long id = insertByBo(bo);
            confirmInternal(id);
            return;
        }
        confirmInternal(bo.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    public void confirm(Long id) {
        confirmInternal(id);
    }

    private void confirmInternal(Long id) {
        int claimed = claimFinish(id);
        if (claimed == 0) {
            // 当前读，避免 REPEATABLE READ 快照读到旧的 PENDING
            ShipmentOrder current = selectForUpdate(id);
            if (current == null) {
                throw new BaseException("出库单不存在");
            }
            if (ServiceConstants.ShipmentOrderStatus.FINISH.equals(current.getOrderStatus())) {
                return; // 持久幂等：已完成，不再扣减
            }
            if (ServiceConstants.ShipmentOrderStatus.INVALID.equals(current.getOrderStatus())) {
                throw new ServiceException("出库失败", HttpStatus.CONFLICT,
                    "出库单【" + current.getOrderNo() + "】已取消，不能出库");
            }
            throw new ServiceException("出库失败", HttpStatus.CONFLICT,
                "出库单状态已变化，请刷新后重试");
        }
        ShipmentOrderVo existing = queryById(id);
        List<ShipmentOrderDetailBo> persisted = loadPersistedDetails(existing);
        inventoryService.consume(persisted, id, existing.getOrderNo());
        ShipmentOrderBo historyBo = new ShipmentOrderBo();
        historyBo.setId(id);
        historyBo.setOrderNo(existing.getOrderNo());
        historyBo.setWarehouseId(existing.getWarehouseId());
        historyBo.setOptType(existing.getOptType());
        historyBo.setDetails(persisted);
        inventoryHistoryService.saveInventoryHistory(historyBo,
            ServiceConstants.InventoryHistoryOrderType.SHIPMENT, false);
    }

    private List<ShipmentOrderDetailBo> loadPersistedDetails(ShipmentOrderVo order) {
        return order.getDetails().stream().map(detail -> {
            ShipmentOrderDetailBo d = new ShipmentOrderDetailBo();
            d.setId(detail.getId());
            d.setOrderId(order.getId());
            d.setSkuId(detail.getSkuId());
            d.setWarehouseId(detail.getWarehouseId());
            d.setQuantity(detail.getQuantity());
            d.setAmount(detail.getAmount());
            d.setRemark(detail.getRemark());
            return d;
        }).toList();
    }

    private void validateBeforeShipment(ShipmentOrderBo bo) {
        if (Objects.isNull(bo.getId()) && StringUtils.isBlank(bo.getOrderNo())) {
            throw new ServiceException("出库单号不能为空", HttpStatus.BAD_REQUEST);
        }
        if (CollUtil.isEmpty(bo.getDetails())) {
            throw new BaseException("商品明细不能为空！");
        }
    }

    private void validateShipmentDetails(ShipmentOrderBo bo) {
        if (StringUtils.isBlank(bo.getOrderNo())) {
            throw new ServiceException("出库单号不能为空", HttpStatus.BAD_REQUEST);
        }
        if (bo.getOrderNo().length() > 22) {
            throw new ServiceException("出库单号长度不能超过22", HttpStatus.BAD_REQUEST);
        }
        if (CollUtil.isEmpty(bo.getDetails())) {
            throw new ServiceException("商品明细不能为空", HttpStatus.BAD_REQUEST);
        }
        Set<String> keys = new java.util.HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (ShipmentOrderDetailBo detail : bo.getDetails()) {
            if (detail.getSkuId() == null || detail.getWarehouseId() == null) {
                throw new ServiceException("明细缺少SKU或仓库", HttpStatus.BAD_REQUEST);
            }
            if (bo.getWarehouseId() != null
                && !bo.getWarehouseId().equals(detail.getWarehouseId())) {
                throw new ServiceException("明细仓库必须与表头仓库一致", HttpStatus.BAD_REQUEST);
            }
            BigDecimal qty = detail.getQuantity();
            if (qty == null || qty.signum() <= 0) {
                throw new ServiceException("出库数量必须大于0", HttpStatus.BAD_REQUEST);
            }
            if (qty.stripTrailingZeros().scale() > 2) {
                throw new ServiceException("出库数量最多2位小数", HttpStatus.BAD_REQUEST);
            }
            String key = detail.getWarehouseId() + ":" + detail.getSkuId();
            if (!keys.add(key)) {
                throw new ServiceException("同一出库单存在重复的仓库+SKU明细", HttpStatus.BAD_REQUEST);
            }
            total = total.add(qty);
        }
        if (total.compareTo(new BigDecimal("99999999.99")) > 0) {
            throw new ServiceException("出库汇总数量超出表头字段范围", HttpStatus.BAD_REQUEST);
        }
        bo.setTotalQuantity(total);
    }

    public Long queryIdByOrderNo(String orderNo) {
        ShipmentOrderVo shipmentOrder = shipmentOrderMapper.selectVoOne(
            new QueryWrapper<ShipmentOrder>().eq("order_no", orderNo));
        return shipmentOrder != null ? shipmentOrder.getId() : null;
    }
}
