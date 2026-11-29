package com.onetoall.user.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.onetoall.user.entity.User;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserMapper extends BaseMapper<User> {
}
