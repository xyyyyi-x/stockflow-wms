package com.ruoyi.wms.service;

import com.ruoyi.common.core.constant.HttpStatus;
import com.ruoyi.common.core.exception.ServiceException;
import com.ruoyi.common.satoken.utils.LoginHelper;
import com.ruoyi.wms.domain.entity.InventoryReservationLog;
import com.ruoyi.wms.mapper.InventoryReservationLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 预占日志：必须随库存事务一起提交/回滚。
 */
@RequiredArgsConstructor
@Service
public class InventoryReservationLogService {

    public static final int RESERVE = 1;
    public static final int RELEASE = 2;
    public static final int CONSUME = 3;

    private final InventoryReservationLogMapper mapper;

    public void log(Long orderId, String orderNo, Long detailId, Long skuId,
                    Long warehouseId, int operation, BigDecimal quantity,
                    BigDecimal reservedBefore, BigDecimal reservedAfter) {
        InventoryReservationLog log = new InventoryReservationLog();
        log.setOrderId(orderId);
        log.setOrderNo(orderNo);
        log.setDetailId(detailId);
        log.setSkuId(skuId);
        log.setWarehouseId(warehouseId);
        log.setOperation(operation);
        log.setQuantity(quantity);
        log.setReservedBefore(reservedBefore);
        log.setReservedAfter(reservedAfter);
        log.setCreateBy(currentOperator());
        log.setCreateTime(LocalDateTime.now());
        try {
            mapper.insert(log);
        } catch (DuplicateKeyException e) {
            // (detail_id, operation) 唯一键：重复释放/核销必须回滚
            throw new ServiceException("预占日志重复：" + detailId + "/" + operation,
                HttpStatus.CONFLICT);
        }
    }

    private String currentOperator() {
        try {
            String username = LoginHelper.getUsername();
            return username == null || username.isBlank() ? "system" : username;
        } catch (Exception ignored) {
            return "system";
        }
    }
}
