package com.ruoyi.wms.service;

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
import com.ruoyi.wms.domain.bo.CheckOrderBo;
import com.ruoyi.wms.domain.bo.CheckOrderDetailBo;
import com.ruoyi.wms.domain.entity.CheckOrder;
import com.ruoyi.wms.domain.entity.CheckOrderDetail;
import com.ruoyi.wms.domain.vo.CheckOrderDetailVo;
import com.ruoyi.wms.domain.vo.CheckOrderVo;
import com.ruoyi.wms.mapper.CheckOrderMapper;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.SerializationUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 库存盘点单据Service业务层处理
 *
 * @author zcc
 * @date 2024-08-13
 */
@RequiredArgsConstructor
@Service
public class CheckOrderService {

    private final CheckOrderMapper checkOrderMapper;
    private final CheckOrderDetailService checkOrderDetailService;
    private final InventoryService inventoryService;
    private final InventoryHistoryService inventoryHistoryService;

    /**
     * 查询库存盘点单据
     */
    public CheckOrderVo queryById(Long id){
        CheckOrderVo checkOrderVo = checkOrderMapper.selectVoById(id);
        if (checkOrderVo == null) {
            throw new BaseException("盘库单不存在");
        }
        checkOrderVo.setDetails(checkOrderDetailService.queryByCheckOrderId(id));
        return checkOrderVo;
    }

    /**
     * 查询库存盘点单据列表
     */
    public TableDataInfo<CheckOrderVo> queryPageList(CheckOrderBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<CheckOrder> lqw = buildQueryWrapper(bo);
        Page<CheckOrderVo> result = checkOrderMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    /**
     * 查询库存盘点单据列表
     */
    public List<CheckOrderVo> queryList(CheckOrderBo bo) {
        LambdaQueryWrapper<CheckOrder> lqw = buildQueryWrapper(bo);
        return checkOrderMapper.selectVoList(lqw);
    }

    private LambdaQueryWrapper<CheckOrder> buildQueryWrapper(CheckOrderBo bo) {
        Map<String, Object> params = bo.getParams();
        LambdaQueryWrapper<CheckOrder> lqw = Wrappers.lambdaQuery();
        lqw.eq(StringUtils.isNotBlank(bo.getOrderNo()), CheckOrder::getOrderNo, bo.getOrderNo());
        lqw.eq(bo.getOrderStatus() != null, CheckOrder::getOrderStatus, bo.getOrderStatus());
        lqw.eq(bo.getTotalQuantity() != null, CheckOrder::getTotalQuantity, bo.getTotalQuantity());
        lqw.eq(bo.getWarehouseId() != null, CheckOrder::getWarehouseId, bo.getWarehouseId());
        lqw.orderByDesc(BaseEntity::getCreateTime);
        return lqw;
    }

    /**
     * 新增库存盘点单据
     */
    @Transactional
    public void insertByBo(CheckOrderBo bo) {
        // 校验盘库单号唯一性
        validateCheckOrderNo(bo.getOrderNo());
        BigDecimal total = validateOrderDetails(bo);
        // 创建盘库单：主键/审计/归属由服务端控制
        CheckOrder add = MapstructUtils.convert(bo, CheckOrder.class);
        add.setId(null);
        add.setOrderStatus(ServiceConstants.CheckOrderStatus.PENDING);
        add.setTotalQuantity(total);
        add.setCreateBy(null);
        add.setCreateTime(null);
        add.setUpdateBy(null);
        add.setUpdateTime(null);
        checkOrderMapper.insert(add);
        bo.setId(add.getId());
        // 创建盘库单明细
        List<CheckOrderDetail> addDetailList = MapstructUtils.convert(bo.getDetails(), CheckOrderDetail.class);
        addDetailList.forEach(it -> {
            it.setId(null);
            it.setOrderId(add.getId());
            it.setCreateBy(null);
            it.setCreateTime(null);
            it.setUpdateBy(null);
            it.setUpdateTime(null);
        });
        checkOrderDetailService.saveDetails(addDetailList);
    }

    private void validateCheckOrderNo(String checkOrderNo) {
        LambdaQueryWrapper<CheckOrder> lambdaQueryWrapper = Wrappers.lambdaQuery();
        lambdaQueryWrapper.eq(CheckOrder::getOrderNo, checkOrderNo);
        if (checkOrderMapper.exists(lambdaQueryWrapper)) {
            throw new BaseException("盘库单号重复，请手动修改");
        }
    }

    /**
     * 修改库存盘点单据
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateByBo(CheckOrderBo bo) {
        lockEditable(bo.getId());
        BigDecimal total = validateOrderDetails(bo);
        // 更新盘库单；状态/审计/汇总由服务端控制
        CheckOrder update = MapstructUtils.convert(bo, CheckOrder.class);
        update.setId(bo.getId());
        update.setOrderStatus(null);
        update.setTotalQuantity(total);
        update.setCreateBy(null);
        update.setCreateTime(null);
        update.setUpdateBy(null);
        update.setUpdateTime(null);
        checkOrderMapper.updateById(update);
        // 保存盘库单明细；明细必须属于当前订单
        List<CheckOrderDetail> detailList = MapstructUtils.convert(bo.getDetails(), CheckOrderDetail.class);
        detailList.forEach(it -> {
            if (it.getId() != null) {
                CheckOrderDetailVo dbDetail = checkOrderDetailService.queryById(it.getId());
                if (dbDetail == null || !bo.getId().equals(dbDetail.getOrderId())) {
                    throw new ServiceException("明细不属于当前盘库单", HttpStatus.CONFLICT);
                }
            }
            it.setOrderId(bo.getId());
        });
        checkOrderDetailService.saveDetails(detailList);
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Long id) {
        CheckOrder existing = selectForUpdate(id);
        if (existing == null) {
            throw new BaseException("盘库单不存在");
        }
        if (ServiceConstants.CheckOrderStatus.FINISH.equals(existing.getOrderStatus())) {
            throw new ServiceException("删除失败", HttpStatus.CONFLICT,
                "盘库单【" + existing.getOrderNo() + "】已盘库完成，无法删除！");
        }
        if (!ServiceConstants.CheckOrderStatus.PENDING.equals(existing.getOrderStatus())) {
            throw new ServiceException("删除失败", HttpStatus.CONFLICT, "盘库单状态不允许删除");
        }
        var details = checkOrderDetailService.queryByCheckOrderId(id);
        if (!details.isEmpty()) {
            checkOrderDetailService.deleteByIds(
                details.stream().map(d -> d.getId()).collect(java.util.stream.Collectors.toList()));
        }
        checkOrderMapper.deleteById(id);
    }

    private CheckOrder selectForUpdate(Long id) {
        return checkOrderMapper.selectOne(
            Wrappers.<CheckOrder>lambdaQuery().eq(CheckOrder::getId, id).last("FOR UPDATE"));
    }

    private void validateIdBeforeDelete(Long id) {
        CheckOrderVo checkOrderVo = queryById(id);
        if (checkOrderVo == null) {
            throw new BaseException("盘库单不存在");
        }
        if (ServiceConstants.CheckOrderStatus.FINISH.equals(checkOrderVo.getOrderStatus())) {
            throw new ServiceException("盘库单【" + checkOrderVo.getOrderNo() + "】已盘库完成，无法删除！");
        }
    }

    /**
     * @param bo
     */
    @Transactional(rollbackFor = Exception.class)
    public void check(CheckOrderBo bo) {
        // 保存盘库单 check order
        if (Objects.isNull(bo.getId())) {
            insertByBo(bo);
        } else {
            int claimed = claimFinish(bo.getId());
            if (claimed == 0) {
                CheckOrder current = selectForUpdate(bo.getId());
                if (current == null) {
                    throw new BaseException("盘库单不存在");
                }
                if (ServiceConstants.CheckOrderStatus.FINISH.equals(current.getOrderStatus())) {
                    return; // 幂等：已完成
                }
                throw new ServiceException("盘库失败", HttpStatus.CONFLICT,
                    "盘库单【" + current.getOrderNo() + "】不是待盘库状态");
            }
            CheckOrderVo existing = queryById(bo.getId());
            bo.setOrderNo(existing.getOrderNo());
            bo.setWarehouseId(existing.getWarehouseId());
            bo.setDetails(loadPersistedDetails(existing));
        }
        // 保存库存 inventory
        inventoryService.updateInventory(bo.getDetails());
        // 新增库存记录 inventory history
        CheckOrderBo filterBo = this.filterCheckOrderDetail(bo);
        inventoryHistoryService.saveInventoryHistory(filterBo, ServiceConstants.InventoryHistoryOrderType.CHECK, true);
        markFinishDirect(bo.getId());
    }

    private BigDecimal validateOrderDetails(CheckOrderBo bo) {
        if (bo.getWarehouseId() == null) {
            throw new ServiceException("仓库不能为空", HttpStatus.BAD_REQUEST);
        }
        if (bo.getDetails() == null || bo.getDetails().isEmpty()) {
            throw new ServiceException("盘库明细不能为空", HttpStatus.BAD_REQUEST);
        }
        Set<String> keys = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (CheckOrderDetailBo detail : bo.getDetails()) {
            if (detail.getSkuId() == null) {
                throw new ServiceException("明细缺少SKU", HttpStatus.BAD_REQUEST);
            }
            if (detail.getWarehouseId() == null
                || !detail.getWarehouseId().equals(bo.getWarehouseId())) {
                throw new ServiceException("明细仓库必须与表头仓库一致", HttpStatus.BAD_REQUEST);
            }
            BigDecimal book = detail.getQuantity() == null ? BigDecimal.ZERO : detail.getQuantity();
            BigDecimal target = detail.getCheckQuantity();
            if (target == null || target.signum() < 0 || book.signum() < 0) {
                throw new ServiceException("盘点数量非法", HttpStatus.BAD_REQUEST);
            }
            if (target.stripTrailingZeros().scale() > 2
                || target.compareTo(new BigDecimal("999999999999999999.99")) > 0) {
                throw new ServiceException("盘点数量非法", HttpStatus.BAD_REQUEST);
            }
            String key = detail.getWarehouseId() + ":" + detail.getSkuId();
            if (!keys.add(key)) {
                throw new ServiceException("同一盘库单存在重复的仓库+SKU明细", HttpStatus.BAD_REQUEST);
            }
            detail.setQuantity(book);
            total = total.add(target);
        }
        if (total.compareTo(new BigDecimal("99999999.99")) > 0) {
            throw new ServiceException("盘库汇总数量超出表头字段范围", HttpStatus.BAD_REQUEST);
        }
        bo.setTotalQuantity(total);
        return total;
    }

    private void lockEditable(Long id) {
        if (id == null) {
            return;
        }
        CheckOrder existing = checkOrderMapper.selectOne(
            Wrappers.<CheckOrder>lambdaQuery().eq(CheckOrder::getId, id).last("FOR UPDATE"));
        if (existing == null) {
            throw new BaseException("盘库单不存在");
        }
        if (!ServiceConstants.CheckOrderStatus.PENDING.equals(existing.getOrderStatus())) {
            throw new ServiceException("修改失败", HttpStatus.CONFLICT,
                "盘库单【" + existing.getOrderNo() + "】不是待盘库状态，不能修改");
        }
    }

    private void markFinishDirect(Long id) {
        CheckOrder update = new CheckOrder();
        update.setId(id);
        update.setOrderStatus(ServiceConstants.CheckOrderStatus.FINISH);
        checkOrderMapper.updateById(update);
    }

    private int claimFinish(Long id) {
        return checkOrderMapper.update(null,
            Wrappers.<CheckOrder>lambdaUpdate()
                .eq(CheckOrder::getId, id)
                .eq(CheckOrder::getOrderStatus, ServiceConstants.CheckOrderStatus.PENDING)
                .set(CheckOrder::getOrderStatus, ServiceConstants.CheckOrderStatus.FINISH));
    }

    private List<CheckOrderDetailBo> loadPersistedDetails(CheckOrderVo order) {
        return order.getDetails().stream().map(detail -> {
            CheckOrderDetailBo d = new CheckOrderDetailBo();
            d.setId(detail.getId());
            d.setOrderId(order.getId());
            d.setSkuId(detail.getSkuId());
            d.setWarehouseId(detail.getWarehouseId());
            d.setQuantity(detail.getQuantity());
            d.setAmount(detail.getAmount());
            d.setRemark(detail.getRemark());
            d.setCheckQuantity(detail.getCheckQuantity());
            d.setInventoryId(detail.getInventoryId());
            return d;
        }).toList();
    }

    private CheckOrderBo filterCheckOrderDetail(CheckOrderBo bo) {
        CheckOrderBo filterBo = SerializationUtils.clone(bo);
        List<CheckOrderDetailBo> details = filterBo.getDetails().stream().filter(detail -> {
            BigDecimal result = detail.getCheckQuantity().subtract(detail.getQuantity());
            return result.signum() != 0;
        }).map(detail->{
            BigDecimal result = detail.getCheckQuantity().subtract(detail.getQuantity());
            detail.setBeforeQuantity(detail.getQuantity());
            detail.setAfterQuantity(detail.getCheckQuantity());
            detail.setQuantity(result);
            return detail;
        }).toList();
        filterBo.setDetails(details);
        return filterBo;
    }
}
