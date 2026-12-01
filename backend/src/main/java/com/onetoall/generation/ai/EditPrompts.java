package com.onetoall.generation.ai;

import com.onetoall.generation.edit.CssRule;
import com.onetoall.generation.edit.ElementRange;

import java.util.List;
import java.util.Map;

/**
 * 点选修改的提示词：给元素片段与相关样式，要求模型返回新片段，不返回位置。
 */
public final class EditPrompts {

    private static final int MAX_RULE_CHARS = 1500;

    public static final String SYSTEM = """
            你是资深前端工程师，正在修改一个已经生成好的网页中的某一个元素。
            只输出一个 JSON 对象，不要解释，不要 Markdown 围栏。

            格式：
            {"element":"<选中元素修改后的完整源码>","styles":[{"id":"css-1","content":"<整条样式规则>"}]}

            硬性要求：
            1. element 必须是选中元素从开始标签到结束标签的完整新源码，保留原来的 data-oid 值，
               新增的子元素写在里面，不要在片段外添加其它内容。
            2. 只改与要求相关的部分；没有提到的文字、结构、类名、交互保持原样。
            3. 需要改样式时，styles 里返回整条规则（选择器 + 花括号），id 必须是给出的样式编号，
               选择器不能变，不能新增样式文件；不需要改样式时返回空数组。
            4. 需要行为时，在 element 里使用内联 onclick 或内联 <script>，不要要求修改其它文件。
            5. 不引用外部资源，本地资源使用同目录相对路径。
            6. 界面文案使用中文。
            """;

    private EditPrompts() {
    }

    public static String user(String instruction, ElementRange element, String fragment,
                              List<CssRule> rules, Map<String, String> files,
                              List<String> history) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("修改要求：\n").append(instruction).append("\n\n");
        if (history != null && !history.isEmpty()) {
            prompt.append("最近几次的要求（仅用于理解指代；当前文件是最新状态）：\n");
            for (String item : history) {
                prompt.append("- ").append(item.length() > 200 ? item.substring(0, 200) : item)
                        .append('\n');
            }
            prompt.append('\n');
        }
        prompt.append("选中元素：\n")
                .append("- 文件：").append(element.path()).append('\n')
                .append("- data-oid：").append(element.oid()).append('\n')
                .append("- 标签：").append(element.tag()).append('\n');
        if (!element.id().isEmpty()) {
            prompt.append("- id：").append(element.id()).append('\n');
        }
        if (!element.classes().isEmpty()) {
            prompt.append("- class：").append(String.join(" ", element.classes())).append('\n');
        }
        prompt.append("\n元素源码：\n```html\n").append(fragment).append("\n```\n");

        if (!rules.isEmpty()) {
            prompt.append("\n与这个元素相关的样式规则（需要修改时按 id 引用）：\n");
            for (CssRule rule : rules) {
                prompt.append("/* ").append(rule.id()).append(" · ").append(rule.file())
                        .append(" · ").append(rule.selector()).append(" */\n");
                String text = rule.text(files.get(rule.file()));
                if (text.length() > MAX_RULE_CHARS) {
                    text = text.substring(0, MAX_RULE_CHARS) + "\n/* … */";
                }
                prompt.append(text).append("\n");
            }
        } else {
            prompt.append("\n没有找到与这个元素相关的样式规则；样式改动请写进 element 的 style 属性或内联 <style>。\n");
        }

        prompt.append("\n应用当前文件：").append(String.join("、", files.keySet())).append('\n');
        prompt.append("只返回上面格式的 JSON。");
        return prompt.toString();
    }

    public static String repairUser(String user, String error) {
        return user + "\n\n上一次返回不合法：" + error + "\n请严格按格式重新返回。";
    }
}
