package com.onetoall.generation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.onetoall.generation.entity.GenerationTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface GenerationTaskMapper extends BaseMapper<GenerationTask> {

    /**
     * 抢占配额结算权：只有把 0 改成 1 的那次调用会真正结算或退还，避免重复入账。
     */
    @Update("update generation_task set quota_settled = 1 where id = #{taskId} and quota_settled = 0")
    int claimQuotaSettlement(@Param("taskId") Long taskId);
}
