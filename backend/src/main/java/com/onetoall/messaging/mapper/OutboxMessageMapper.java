package com.onetoall.messaging.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.onetoall.messaging.entity.OutboxMessage;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OutboxMessageMapper extends BaseMapper<OutboxMessage> {
}
