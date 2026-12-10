package com.onetoall.quota.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.onetoall.quota.entity.QuotaAccount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface QuotaAccountMapper extends BaseMapper<QuotaAccount> {

    @Update("""
            update quota_account
            set experience_balance = experience_balance - 1
            where user_id = #{userId}
              and experience_balance > 0
            """)
    int reserveExperience(@Param("userId") Long userId);

    @Update("""
            update quota_account
            set experience_balance = experience_balance + 1
            where user_id = #{userId}
            """)
    int refundExperience(@Param("userId") Long userId);

    /**
     * 条件扣减：余额不足或当日次数用完时一行都不更新，由数据库保证并发下不会扣成负数。
     * 日期变了先把当日用量重置为本次，再计入一次。
     */
    @Update("""
            update quota_account
            set balance        = balance - #{points},
                daily_used     = if(daily_reset_on < curdate(), 1, daily_used + 1),
                daily_reset_on = curdate()
            where user_id = #{userId}
              and balance >= #{points}
              and (daily_reset_on < curdate() or daily_used < daily_limit)
            """)
    int reserve(@Param("userId") Long userId, @Param("points") int points);

    /**
     * 失败或取消时全额退还预扣，并把这天记的一次用量减回去。
     */
    @Update("""
            update quota_account
            set balance    = balance + #{points},
                daily_used = greatest(daily_used - 1, 0)
            where user_id = #{userId}
            """)
    int refund(@Param("userId") Long userId, @Param("points") int points);

    /**
     * 讨论回合只扣积分，不占每日生成次数；余额不足时不更新。
     */
    @Update("""
            update quota_account
            set balance = balance - #{points}
            where user_id = #{userId}
              and balance >= #{points}
            """)
    int reserveDiscussion(@Param("userId") Long userId, @Param("points") int points);

    /**
     * 按实际用量结算：delta 为正表示退还多扣的，为负表示补扣；补扣最多扣到 0，不出现负余额。
     */
    @Update("""
            update quota_account
            set balance = greatest(balance + #{delta}, 0)
            where user_id = #{userId}
            """)
    int adjust(@Param("userId") Long userId, @Param("delta") long delta);
}
