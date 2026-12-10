package com.onetoall.generation.ai;

import com.onetoall.common.exception.GenerationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

/** 以十亿分之一元入账。调用前提交预留，进程崩溃或缺失用量时仍占用预算。 */
@Service
public class ModelBudget {
    private static final ZoneId BILLING_ZONE = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate db;
    private final long taskLimit;
    private final long dailyLimit;
    private final ThreadLocal<Workflow> current = new ThreadLocal<>();

    public ModelBudget(JdbcTemplate db, @Value("${app.budget.task-yuan:1}") BigDecimal taskLimit,
                       @Value("${app.budget.daily-yuan:10}") BigDecimal dailyLimit) {
        this.db = db;
        this.taskLimit = taskLimit.movePointRight(9).longValueExact();
        this.dailyLimit = dailyLimit.movePointRight(9).longValueExact();
        if (this.taskLimit < 0 || this.dailyLimit < 0) {
            throw new IllegalArgumentException("模型预算不能为负");
        }
    }

    public interface Scope extends AutoCloseable {
        @Override void close();
    }

    private record Workflow(String key, Long taskId) {}

    // 上一项任务结束后到下一项任务执行完毕是一份预算，包括期间的多轮澄清。
    public Scope open(long appId, Long taskId) {
        Long previous = taskId == null
                ? db.queryForObject("""
                    select coalesce(max(id), 0) from generation_task where app_id=?
                      and status in ('succeeded','failed','canceled')
                    """, Long.class, appId)
                : db.queryForObject("select coalesce(max(id), 0) from generation_task where app_id=? and id<?",
                    Long.class, appId, taskId);
        Workflow outer = current.get();
        current.set(new Workflow("app/" + appId + "/after/" + previous, taskId));
        return () -> {
            if (outer == null) current.remove();
            else current.set(outer);
        };
    }

    record Reservation(String id, LocalDate day, String workflow, Long taskId, String model,
                       int outputLimit, long amount) {}

    public static BigDecimal costOf(ModelGateway.ModelReply reply) {
        return BigDecimal.valueOf(Rate.forPrompt(reply.model(), reply.promptTokens())
                .cost(reply.promptTokens(), reply.completionTokens()), 9);
    }

    // 百炼中国内地标准实时推理，不扣减缓存、免费额度或促销优惠。
    record Rate(long input, long output) {
        static Rate forPrompt(String model, int tokens) {
            return switch (model) {
                case "qwen3.8-flash" -> new Rate(800, 2700);
                case "qwen3.7-flash" -> tokens <= 32_000 ? new Rate(200, 800)
                        : tokens <= 256_000 ? new Rate(600, 2400) : new Rate(1200, 4800);
                case "qwen3.7-plus" -> tokens <= 256_000 ? new Rate(2000, 8000) : new Rate(6000, 24000);
                default -> throw new IllegalArgumentException("缺少模型价格：" + model);
            };
        }

        long cost(int prompt, int completion) {
            return input * prompt + output * completion;
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Reservation reserve(String model, String stage, int inputBound, int maxOutput) {
        Workflow work = current.get();
        if (work == null) throw new IllegalStateException("模型调用缺少任务预算");
        LocalDate day = LocalDate.now(BILLING_ZONE);
        String dayKey = "day/" + day;
        long dailyLeft = dailyLimit - lock(dayKey);
        long taskLeft = taskLimit - lock(work.key());
        Rate rate = Rate.forPrompt(model, inputBound);
        long inputCost = rate.cost(inputBound, 0);
        long available = Math.min(dailyLeft, taskLeft) - inputCost;
        if (available < rate.output() || maxOutput < 1) {
            throw new GenerationException("MODEL_BUDGET", dailyLeft < taskLeft
                    ? "今日模型预算不足，本次调用已停止" : "本次任务模型预算不足，本次调用已停止");
        }
        int output = (int) Math.min(maxOutput, available / rate.output());
        long amount = rate.cost(inputBound, output);
        adjust(dayKey, amount);
        adjust(work.key(), amount);
        String id = UUID.randomUUID().toString();
        db.update("""
                insert into model_call(id,budget_day,workflow_key,task_id,model,stage,input_bound,output_limit,reserved_nano)
                values (?,?,?,?,?,?,?,?,?)
                """, id, day, work.key(), work.taskId(), model, stage, inputBound, output, amount);
        return new Reservation(id, day, work.key(), work.taskId(), model, output, amount);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void settle(Reservation hold, int prompt, int completion) {
        if (prompt <= 0 || completion < 0) return;
        long cost = Rate.forPrompt(hold.model(), prompt).cost(prompt, completion);
        int changed = db.update("""
                update model_call set prompt_tokens=?, completion_tokens=?, cost_nano=?
                where id=? and cost_nano is null
                """, prompt, completion, cost, hold.id());
        if (changed == 0) return;
        adjust("day/" + hold.day(), cost - hold.amount());
        adjust(hold.workflow(), cost - hold.amount());
        if (hold.taskId() != null) {
            db.update("update generation_task set cost=cost+? where id=?",
                    BigDecimal.valueOf(cost, 9), hold.taskId());
        }
    }

    private long lock(String key) {
        db.update("""
                insert into model_budget_bucket(bucket_key) values (?)
                on duplicate key update used_nano=used_nano
                """, key);
        return db.queryForObject("select used_nano from model_budget_bucket where bucket_key=? for update",
                Long.class, key);
    }

    private void adjust(String key, long delta) {
        db.update("update model_budget_bucket set used_nano=used_nano+? where bucket_key=?", delta, key);
    }
}
