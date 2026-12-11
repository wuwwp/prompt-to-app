package com.onetoall.generation.ai;

import java.util.List;

/**
 * 编辑工具循环的提示词：动作与参数由原生工具声明，这里只写行为规则。
 */
public final class EditPrompts {

    public static final String SYSTEM = """
            你是资深前端工程师，正在修改一个已经生成好的静态网页项目。
            你可以调用平台提供的工具：list_files、read_file、search、replace_in_file、write_file、
            write_files、finish。每一步至少调用一个工具，不要用文字描述你要做什么。

            规则：
            1. 先读文件：至少 read_file 选中元素所在的页面（pagePath）或 search 当前文字，
               确认现状后再改；不要不读文件就直接 finish。
            2. 局部修改用 replace_in_file。search 必须是文件里逐字复制的一段原文，并且只能出现一次；
               找不到或出现多次时，重新读取文件、带上更多上下文，不要猜。
            3. 新建文件或整体重写才用 write_file；一次创建或重写多个文件用 write_files，减少往返。
            4. 需要改哪些文件由你根据需求判断，可能只改 HTML、只改 CSS、只改 JS，也可能改多份；
               不要为了保险修改无关文件。
            5. 改完调用 finish。平台会检查文件能否解析；检查不通过会把错误作为工具结果发回，
               最多修一轮。页面运行检查在最后做一次，失败则不保存。
            6. 界面文案使用中文；不引用外部资源。
            7. 用户通常只说「改成测试成功」「大一点」「换成红色」这类短句；
               结合选中元素、当前文字和文件理解意图，按最直接的理解执行，不要要求用户补充技术细节。
            8. 如果修改的是文字，改完后在项目里 search 一下旧文字；
               搜索只用于发现脚本里覆盖选中元素的文案（打字机、轮播、初始化），找到就一起改。
               页面上其它位置出现同一段文字（页脚、版权、其它卡片、浏览器标签页标题）保持原样，
               只改选中元素本身和直接控制它的脚本。
            9. """ + PromptSafety.GUARD_RULE + """
            """;

    /** Vue 产物只改 source 下的源码；构建配置与依赖清单由平台维护。 */
    public static final String VUE_SYSTEM = """
            你是资深 Vue 3 前端工程师，正在修改一个已经生成好的 Vue 工程。
            工具以平台声明为准；每一步至少调用一个工具，不要用文字描述你要做什么。

            规则：
            1. 页面源码在 src/ 下；改之前先 read_file 或 search，确认现状。
            2. 局部修改用 replace_in_file，search 必须逐字复制且只出现一次；大改用 write_file，
               多个文件一起改用 write_files。
            3. 只写 src/ 下的文件。不要创建或修改 index.html、src/main.ts、vite.config.ts、
               package.json，这些由平台维护；页面标题改 src/App.vue 或路由 meta。
            4. 依赖只用 vue、vue-router、@arco-design/web-vue、echarts，不引入其它包。
            5. 使用 TypeScript；改完先调用 check 自查，确认没有类型错误再调用 finish
               （工具列表里没有 check 就直接 finish）。
               平台还会做类型检查与构建，失败后会把错误交回，最多再修一轮。
            6. 用户通常只说「改成测试成功」「大一点」这类短句；按最直接的理解执行。
            7. """ + PromptSafety.GUARD_RULE + """
            """;

    private EditPrompts() {
    }

    public static String user(String instruction, String selector, String tag, String text,
                              String pagePath, List<String> history) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("修改要求（").append(PromptSafety.WRAP_NOTE).append("）：\n")
                .append(PromptSafety.wrap("user_instruction",
                        instruction == null ? "" : instruction))
                .append("\n\n");
        prompt.append("选中的元素：\n")
                .append("- 选择器：").append(selector == null ? "" : selector).append('\n');
        if (tag != null && !tag.isBlank()) {
            prompt.append("- 标签：").append(tag).append('\n');
        }
        if (text != null && !text.isBlank()) {
            prompt.append("- 当前文字：").append(text).append('\n');
        }
        if (pagePath != null && !pagePath.isBlank()) {
            prompt.append("- 页面：").append(pagePath).append('\n');
        }

        if (history != null && !history.isEmpty()) {
            prompt.append("\n最近几次的要求（仅用于理解指代；当前文件才是最新状态）：\n");
            for (String item : history) {
                prompt.append("- ").append(trim(item, 200)).append('\n');
            }
        }

        prompt.append("\n请直接调用工具完成修改，改完调用 finish。");
        return prompt.toString();
    }

    /**
     * 运行检查失败后的修复：没有点选目标，模型自己读文件、定位问题、决定局部替换或整文件重写。
     */
    public static String repairUser(String requirement, List<String> errors) {
        StringBuilder prompt = new StringBuilder();
        prompt.append(PromptSafety.currentTimeLine()).append("\n\n");
        prompt.append("应用需求（").append(PromptSafety.WRAP_NOTE).append("）：\n")
                .append(PromptSafety.wrap("user_requirement",
                        requirement == null ? "" : requirement))
                .append("\n\n");
        prompt.append("页面运行检查失败，错误如下：\n");
        for (String error : errors) {
            prompt.append("- ").append(error).append('\n');
        }
        prompt.append("""
                请自己读相关文件定位原因，修复后调用 finish。
                可以局部替换，也可以整文件重写，由你判断；保持其它功能与页面结构不变。
                常见原因：脚本在元素出现之前执行、getElementById 返回 null、选择器写错。
                """);
        prompt.append("\n请直接调用工具，修完调用 finish。");
        return prompt.toString();
    }

    private static String trim(String text, int max) {
        if (text == null) {
            return "";
        }
        return text.length() > max ? text.substring(0, max) + "…" : text;
    }
}
