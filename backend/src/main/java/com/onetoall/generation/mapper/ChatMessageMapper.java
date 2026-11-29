package com.onetoall.generation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.onetoall.generation.entity.ChatMessage;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {
}
