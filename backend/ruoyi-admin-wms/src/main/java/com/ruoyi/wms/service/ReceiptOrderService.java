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
import com.ruoyi.wms.domain.bo.ReceiptOrderBo;
import com.ruoyi.wms.domain.bo.ReceiptOrderDetailBo;
import com.ruoyi.wms.domain.entity.ReceiptOrder;
import com.ruoyi.wms.domain.entity.ReceiptOrderDetail;
import com.ruoyi.wms.domain.vo.ReceiptOrderDetailVo;
import com.ruoyi.wms.domain.vo.ReceiptOrderVo;
import com.ruoyi.wms.mapper.ReceiptOrderMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 入库单Service业务层处理
 *
 * @author zcc
 * @date 2024-07-19
 */
@RequiredArgsConstructor
@Service
public class ReceiptOrderService {

    private final ReceiptOrderMapper receiptOrderMapper;
    private final ReceiptOrderDetailService receiptOrderDetailService;
    private final InventoryService inventoryService;
    private final InventoryHistoryService inventoryHistoryService;

    /**
     * 查询入库单
     */
    public ReceiptOrderVo queryById(Long id){
        ReceiptOrderVo receiptOrderVo = receiptOrderMapper.selectVoById(id);
        Assert.notNull(receiptOrderVo, "入库单不存在");
        receiptOrderVo.setDetails(receiptOrderDetailService.queryByReceiptOrderId(id));
        return receiptOrderVo;
    }

    public Long queryIdByOrderNo(String orderNo){
        ReceiptOrderVo receiptOrderVo = receiptOrderMapper.selectVoOne(new QueryWrapper<ReceiptOrder>().eq("order_no",orderNo));
        return receiptOrderVo != null ? receiptOrderVo.getId() : null;
    }

    /**
     * 查询入库单列表
     */
    public TableDataInfo<ReceiptOrderVo> queryPageList(ReceiptOrderBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<ReceiptOrder> lqw = buildQueryWrapper(bo);
        Page<ReceiptOrderVo> result = receiptOrderMapper.selectVoPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }

    /**
     * 查询入库单列表
     */
    public List<ReceiptOrderVo> queryList(ReceiptOrderBo bo) {
        LambdaQueryWrapper<ReceiptOrder> lqw = buildQueryWrapper(bo);
        return receiptOrderMapper.selectVoList(lqw);
    }

    private LambdaQueryWrapper<ReceiptOrder> buildQueryWrapper(ReceiptOrderBo bo) {
        Map<String, Object> params = bo.getParams();
        LambdaQueryWrapper<ReceiptOrder> lqw = Wrappers.lambdaQuery();
        lqw.eq(StringUtils.isNotBlank(bo.getOrderNo()), ReceiptOrder::getOrderNo, bo.getOrderNo());
        lqw.eq(bo.getOptType() != null, ReceiptOrder::getOptType, bo.getOptType());
        lqw.eq(bo.getMerchantId() != null, ReceiptOrder::getMerchantId, bo.getMerchantId());
        lqw.eq(StringUtils.isNotBlank(bo.getOrderNo()), ReceiptOrder::getOrderNo, bo.getOrderNo());
        lqw.eq(bo.getTotalAmount() != null, ReceiptOrder::getTotalAmount, bo.getTotalAmount());
        lqw.eq(bo.getOrderStatus() != null, ReceiptOrder::getOrderStatus, bo.getOrderStatus());
        lqw.orderByDesc(BaseEntity::getCreateTime);
        return lqw;
    }

    /**
     * 暂存入库单
     */
    @Transactional
    public Long insertByBo(ReceiptOrderBo bo) {
        // 校验入库单号唯一性
        validateReceiptOrderNo(bo.getOrderNo());
        BigDecimal total = validateOrderDetails(bo);
        // 创建入库单：主键/审计字段/明细归属由服务端控制
        ReceiptOrder add = MapstructUtils.convert(bo, ReceiptOrder.class);
        add.setId(null);
        add.setOrderStatus(ServiceConstants.ReceiptOrderStatus.PENDING);
        add.setTotalQuantity(total);
        add.setCreateBy(null);
        add.setCreateTime(null);
        add.setUpdateBy(null);
        add.setUpdateTime(null);
        receiptOrderMapper.insert(add);
        bo.setId(add.getId());
        List<ReceiptOrderDetailBo> detailBoList = bo.getDetails();
        List<ReceiptOrderDetail> addDetailList = MapstructUtils.convert(detailBoList, ReceiptOrderDetail.class);
        addDetailList.forEach(it -> {
            it.setId(null);
            it.setOrderId(add.getId());
            it.setCreateBy(null);
            it.setCreateTime(null);
            it.setUpdateBy(null);
            it.setUpdateTime(null);
        });
        // 创建入库单明细
        receiptOrderDetailService.saveDetails(addDetailList);
        return add.getId();
    }

    /**
     * 入库：
     * 1.校验
     * 2.保存入库单和入库单明细
     * 3.保存库存明细
     * 4.增加库存
     * 5.保存库存记录
     */
    @Transactional(rollbackFor = Exception.class)
    public void receive(ReceiptOrderBo bo) {
        // 1. 校验
        validateBeforeReceive(bo);
        boolean direct = Objects.isNull(bo.getId());

        // 2. 新建直接入库，或条件抢占已有 PENDING 单
        if (direct) {
            insertByBo(bo);
        } else {
            int claimed = claimFinish(bo.getId());
            if (claimed == 0) {
                ReceiptOrder current = selectForUpdate(bo.getId());
                if (current == null) {
                    throw new BaseException("入库单不存在");
                }
                if (ServiceConstants.ReceiptOrderStatus.FINISH.equals(current.getOrderStatus())) {
                    return; // 幂等：已完成，不重复入库
                }
                throw new ServiceException("入库失败", HttpStatus.CONFLICT,
                    "入库单【" + current.getOrderNo() + "】不是待入库状态");
            }
            ReceiptOrderVo existing = queryById(bo.getId());
            bo.setOrderNo(existing.getOrderNo());
            bo.setWarehouseId(existing.getWarehouseId());
            bo.setOptType(existing.getOptType());
            bo.setDetails(loadPersistedDetails(existing));
        }

        // 3.增加库存
        inventoryService.add(bo.getDetails());

        // 4.保存库存记录
        inventoryHistoryService.saveInventoryHistory(bo,ServiceConstants.InventoryHistoryOrderType.RECEIPT,true);
        if (direct) {
            markFinishDirect(bo.getId());
        }
    }

    private BigDecimal validateOrderDetails(ReceiptOrderBo bo) {
        if (bo.getWarehouseId() == null) {
            throw new ServiceException("仓库不能为空", HttpStatus.BAD_REQUEST);
        }
        if (CollUtil.isEmpty(bo.getDetails())) {
            throw new ServiceException("商品明细不能为空", HttpStatus.BAD_REQUEST);
        }
        Set<String> keys = new HashSet<>();
        BigDecimal total = BigDecimal.ZERO;
        for (ReceiptOrderDetailBo detail : bo.getDetails()) {
            if (detail.getSkuId() == null) {
                throw new ServiceException("明细缺少SKU", HttpStatus.BAD_REQUEST);
            }
            if (detail.getWarehouseId() == null
                || !detail.getWarehouseId().equals(bo.getWarehouseId())) {
                throw new ServiceException("明细仓库必须与表头仓库一致", HttpStatus.BAD_REQUEST);
            }
            BigDecimal qty = detail.getQuantity();
            if (qty == null || qty.signum() <= 0) {
                throw new ServiceException("入库数量必须大于0", HttpStatus.BAD_REQUEST);
            }
            if (qty.stripTrailingZeros().scale() > 2
                || qty.compareTo(new BigDecimal("999999999999999999.99")) > 0) {
                throw new ServiceException("入库数量非法", HttpStatus.BAD_REQUEST);
            }
            String key = detail.getWarehouseId() + ":" + detail.getSkuId();
            if (!keys.add(key)) {
                throw new ServiceException("同一入库单存在重复的仓库+SKU明细", HttpStatus.BAD_REQUEST);
            }
            total = total.add(qty);
        }
        if (total.compareTo(new BigDecimal("99999999.99")) > 0) {
            throw new ServiceException("入库汇总数量超出表头字段范围", HttpStatus.BAD_REQUEST);
        }
        bo.setTotalQuantity(total);
        return total;
    }

    private void validateBeforeReceive(ReceiptOrderBo bo) {
        if (CollUtil.isEmpty(bo.getDetails())) {
            throw new BaseException("商品明细不能为空");
        }
    }

    /**
     * 修改入库单
     */
    @Transactional(rollbackFor = Exception.class)
    public void updateByBo(ReceiptOrderBo bo) {
        lockEditable(bo.getId());
        BigDecimal total = validateOrderDetails(bo);
        // 更新入库单；状态/审计/汇总由服务端控制
        ReceiptOrder update = MapstructUtils.convert(bo, ReceiptOrder.class);
        update.setId(bo.getId());
        update.setOrderStatus(null);
        update.setTotalQuantity(total);
        update.setCreateBy(null);
        update.setCreateTime(null);
        update.setUpdateBy(null);
        update.setUpdateTime(null);
        receiptOrderMapper.updateById(update);
        // 保存入库单明细；明细必须属于当前订单
        List<ReceiptOrderDetail> detailList = MapstructUtils.convert(bo.getDetails(), ReceiptOrderDetail.class);
        List<ReceiptOrderDetailVo> dbList = receiptOrderDetailService.queryByReceiptOrderId(bo.getId());
        Set<Long> ids = detailList.stream().filter(it -> it.getId() != null).map(it -> it.getId()).collect(Collectors.toSet());
        for (ReceiptOrderDetail detail : detailList) {
            if (detail.getId() != null) {
                ReceiptOrderDetailVo dbDetail = receiptOrderDetailService.queryById(detail.getId());
                if (dbDetail == null || !bo.getId().equals(dbDetail.getOrderId())) {
                    throw new ServiceException("明细不属于当前入库单", HttpStatus.CONFLICT);
                }
            }
            detail.setOrderId(bo.getId());
        }
        List<ReceiptOrderDetailVo> delList = dbList.stream().filter(it -> !ids.contains(it.getId())).collect(Collectors.toList());
        if (CollectionUtil.isNotEmpty(delList)) {
            receiptOrderDetailService.deleteByIds(delList.stream().map(it->it.getId()).collect(Collectors.toList()));
        }
        receiptOrderDetailService.saveDetails(detailList);
    }

    private void lockEditable(Long id) {
        if (id == null) {
            return;
        }
        ReceiptOrder existing = receiptOrderMapper.selectOne(
            Wrappers.<ReceiptOrder>lambdaQuery().eq(ReceiptOrder::getId, id).last("FOR UPDATE"));
        if (existing == null) {
            throw new BaseException("入库单不存在");
        }
        if (!ServiceConstants.ReceiptOrderStatus.PENDING.equals(existing.getOrderStatus())) {
            throw new ServiceException("修改失败", HttpStatus.CONFLICT,
                "入库单【" + existing.getOrderNo() + "】不是待入库状态，不能修改");
        }
    }

    private void markFinishDirect(Long id) {
        ReceiptOrder update = new ReceiptOrder();
        update.setId(id);
        update.setOrderStatus(ServiceConstants.ReceiptOrderStatus.FINISH);
        receiptOrderMapper.updateById(update);
    }

    private int claimFinish(Long id) {
        return receiptOrderMapper.update(null,
            Wrappers.<ReceiptOrder>lambdaUpdate()
                .eq(ReceiptOrder::getId, id)
                .eq(ReceiptOrder::getOrderStatus, ServiceConstants.ReceiptOrderStatus.PENDING)
                .set(ReceiptOrder::getOrderStatus, ServiceConstants.ReceiptOrderStatus.FINISH));
    }

    private List<ReceiptOrderDetailBo> loadPersistedDetails(ReceiptOrderVo order) {
        return order.getDetails().stream().map(detail -> {
            ReceiptOrderDetailBo d = new ReceiptOrderDetailBo();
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

    /**
     * 入库单作废
     * @param id
     */
    public void editToInvalid(Long id) {
        LambdaUpdateWrapper<ReceiptOrder> wrapper = Wrappers.lambdaUpdate();
        wrapper.eq(ReceiptOrder::getId, id);
        wrapper.set(ReceiptOrder::getOrderStatus, ServiceConstants.ReceiptOrderStatus.INVALID);
        receiptOrderMapper.update(null, wrapper);
    }

    /**
     * 删除入库单
     */
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(Long id) {
        ReceiptOrder existing = selectForUpdate(id);
        if (existing == null) {
            throw new BaseException("入库单不存在");
        }
        if (ServiceConstants.ReceiptOrderStatus.FINISH.equals(existing.getOrderStatus())) {
            throw new ServiceException("删除失败", HttpStatus.CONFLICT,
                "入库单【" + existing.getOrderNo() + "】已入库，无法删除！");
        }
        if (!ServiceConstants.ReceiptOrderStatus.PENDING.equals(existing.getOrderStatus())) {
            throw new ServiceException("删除失败", HttpStatus.CONFLICT, "入库单状态不允许删除");
        }
        List<ReceiptOrderDetailVo> details = receiptOrderDetailService.queryByReceiptOrderId(id);
        if (!details.isEmpty()) {
            receiptOrderDetailService.deleteByIds(
                details.stream().map(ReceiptOrderDetailVo::getId).collect(Collectors.toList()));
        }
        receiptOrderMapper.deleteById(id);
    }

    private ReceiptOrder selectForUpdate(Long id) {
        return receiptOrderMapper.selectOne(
            Wrappers.<ReceiptOrder>lambdaQuery().eq(ReceiptOrder::getId, id).last("FOR UPDATE"));
    }

    private void validateIdBeforeDelete(Long id) {
        ReceiptOrderVo receiptOrderVo = queryById(id);
        Assert.notNull(receiptOrderVo, "入库单不存在");
        if (ServiceConstants.ReceiptOrderStatus.FINISH.equals(receiptOrderVo.getOrderStatus())) {
            throw new ServiceException("删除失败", HttpStatus.CONFLICT,"入库单【" + receiptOrderVo.getOrderNo() + "】已入库，无法删除！");
        }
    }

    public void validateReceiptOrderNo(String receiptOrderNo) {
        LambdaQueryWrapper<ReceiptOrder> receiptOrderLqw = Wrappers.lambdaQuery();
        receiptOrderLqw.eq(ReceiptOrder::getOrderNo, receiptOrderNo);
        ReceiptOrder receiptOrder = receiptOrderMapper.selectOne(receiptOrderLqw);
        Assert.isNull(receiptOrder, "入库单号重复，请手动修改");
    }
}
