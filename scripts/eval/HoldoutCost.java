import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import tools.jackson.databind.ObjectMapper;

/** 只读统计本次评测创建的应用，按预算账本记录加总到十亿分之一元。 */
public class HoldoutCost {
    private static String config(String key, String fallback) {
        return Objects.requireNonNullElse(System.getenv("ONETOALL_MYSQL_" + key), fallback);
    }

    public static void main(String[] args) throws Exception {
        String url = "jdbc:mysql://" + config("HOST", "127.0.0.1") + ":" + config("PORT", "3307")
                + "/" + config("DATABASE", "onetoall") + "?connectionTimeZone=Asia/Shanghai"
                + "&useSSL=false&allowPublicKeyRetrieval=true";
        var totals = new LinkedHashMap<String, Object>();
        try (var db = DriverManager.getConnection(url, config("USER", "onetoall"), config("PASSWORD", ""));
             var query = db.prepareStatement("""
                     select count(*) calls, coalesce(sum(cost_nano), 0) confirmed,
                            coalesce(sum(case when cost_nano is null then reserved_nano else 0 end), 0) reserved,
                            coalesce(sum(cost_nano is null), 0) unknown,
                            coalesce(sum(prompt_tokens), 0) input_tokens,
                            coalesce(sum(completion_tokens), 0) output_tokens
                     from model_call where workflow_key like ?
                     """)) {
            db.setReadOnly(true);
            for (String id : args) {
                query.setString(1, "app/" + Long.parseLong(id) + "/after/%");
                try (var rows = query.executeQuery()) {
                    rows.next();
                    totals.put(id, Map.of("calls", rows.getLong("calls"),
                            "confirmedNano", rows.getLong("confirmed"), "reservedNano", rows.getLong("reserved"),
                            "unknownCalls", rows.getLong("unknown"), "inputTokens", rows.getLong("input_tokens"),
                            "outputTokens", rows.getLong("output_tokens")));
                }
            }
        }
        System.out.println(new ObjectMapper().writeValueAsString(totals));
    }
}
