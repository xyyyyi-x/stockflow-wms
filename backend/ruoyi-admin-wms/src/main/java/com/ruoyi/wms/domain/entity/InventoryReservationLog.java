package com.ruoyi.wms.domain.entity;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 库存预占/释放/核销日志（append-only）。
 * 注意：表只有 create_by/create_time，没有 update 审计列，因此不继承 BaseEntity。
 */
@Data
@TableName("wms_inventory_reservation_log")
public class InventoryReservationLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id")
    private Long id;
    private Long orderId;
    private String orderNo;
    private Long detailId;
    private Long skuId;
    private Long warehouseId;
    /** 1 reserve, 2 release, 3 consume */
    private Integer operation;
    private BigDecimal quantity;
    private BigDecimal reservedBefore;
    private BigDecimal reservedAfter;
    private String createBy;
    private LocalDateTime createTime;
}
