package com.onetoall.admin.mapper;

import com.onetoall.admin.dto.TaskStatsRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理看板的只读查询，放在 admin 模块，避免生成模块反向依赖 admin 的报表类型。
 * 成功率以已结束任务为分母；仍排队或执行中的任务只计入总量。
 */
@Mapper
public interface AdminMetricsMapper {

    @Select("""
            select date(created_at) as day,
                   count(*) as total,
                   sum(case when status = #{succeeded} then 1 else 0 end) as succeeded,
                   sum(case when status = #{failed} then 1 else 0 end) as failed,
                   sum(case when status = #{canceled} then 1 else 0 end) as canceled,
                   sum(case when status in (#{failed}, #{canceled}) and reserved_points > 0
                            then 1 else 0 end) as refunds,
                   coalesce(sum(case when metered.task_id is null then prompt_tokens else 0 end), 0) as prompt_tokens,
                   coalesce(sum(case when metered.task_id is null then completion_tokens else 0 end), 0) as completion_tokens,
                   coalesce(avg(timestampdiff(microsecond, created_at, finished_at)) / 1000, 0)
                       as avg_duration_ms
            from generation_task
            left join (select distinct task_id from model_call where task_id is not null) metered
              on metered.task_id = generation_task.id
            where created_at >= #{from} and created_at < #{to}
            group by date(created_at)
            order by day
            """)
    List<TaskStatsRow> dailyStats(@Param("from") LocalDateTime from,
                                  @Param("to") LocalDateTime to,
                                  @Param("succeeded") String succeeded,
                                  @Param("failed") String failed,
                                  @Param("canceled") String canceled);

    @Select("""
            select budget_day as day, coalesce(sum(prompt_tokens),0) as prompt_tokens,
                   coalesce(sum(completion_tokens),0) as completion_tokens,
                   coalesce(sum(cost_nano),0) * 0.000000001 as cost
            from model_call where budget_day between #{from} and #{to}
            group by budget_day
            """)
    List<TaskStatsRow> modelUsage(@Param("from") java.time.LocalDate from, @Param("to") java.time.LocalDate to);
}
