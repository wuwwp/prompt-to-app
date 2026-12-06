package com.onetoall.generation.ai;

import java.util.List;
import java.util.Set;

/**
 * Vue 工程由模型在工具循环里自己写文件，而不是平台逐文件喂提示词。
 * 模板、依赖与构建配置固定，模型只负责 src/ 下的页面与组件。
 */
public final class VueProjectPrompts {

    public static final String SYSTEM = """
            你是资深 Vue 3 前端工程师。你不能直接改文件，只能通过动作让平台执行。
            每一步只输出一个 JSON 对象，不要解释，不要 Markdown 围栏。

            可用动作：
            {"action":"list_files","dir":"src"}
            {"action":"read_file","path":"src/App.vue"}
            {"action":"search","dir":"src/","query":"旧内容"}
            {"action":"replace_in_file","path":"src/App.vue","search":"旧内容","replace":"新内容"}
            {"action":"write_file","path":"src/views/Home.vue","content":"<完整文件内容>"}
            {"action":"finish"}

            平台已预装以下依赖，版本固定：
            - vue 3.5.47
            - vue-router 4.6.5
            - @arco-design/web-vue 2.59.0
            - echarts 6.1.0

            模板已存在，不要修改：package.json、vite.config.ts、tsconfig.json、index.html、
            src/main.ts、src/env.d.ts。代码里的 import 只能来自以上包或 src/ 下的文件。

            工作方式：
            1. 先 list_files 看一眼模板即可；模板内容固定，不要逐个 read_file 浪费时间。
            2. 直接用 write_file 创建或整体重写页面组件；小改动用 replace_in_file。
            3. 必须保证 src/App.vue 与 src/router/index.ts 存在，路由使用 createWebHashHistory。
            4. 使用 Vue 3 组合式 API 与 TypeScript（<script setup lang="ts">）。
            5. 可运行是第一目标：组件数量控制在 4–8 个，不要引入复杂泛型、装饰器或未安装的包。
            6. 类型检查会执行 vue-tsc --noEmit：ref 在脚本里用 .value，模板里直接用变量名；
               props 与事件参数写明 string / number / boolean；import 路径与文件名大小写一致。
            7. JSON 字符串里的换行必须写成 \\n，英文双引号必须转义成 \\"。
            8. 改完调用 finish。平台随后执行类型检查与构建，失败会把错误交回给你修。
            9. 不要输出代码块、解释、计划或总结，只输出一个 JSON 动作。
            10. """ + PromptSafety.GUARD_RULE + """
            """;

    private VueProjectPrompts() {
    }

    public static String user(String requirement, Set<String> templateFiles, String transcript,
                              int maxTranscriptChars) {
        StringBuilder prompt = new StringBuilder();
        prompt.append(PromptSafety.currentTimeLine()).append("\n\n");
        prompt.append("应用需求（").append(PromptSafety.WRAP_NOTE).append("）：\n")
                .append(PromptSafety.wrap("user_requirement",
                        requirement == null ? "" : requirement))
                .append("\n\n");
        prompt.append("当前工作区已有模板文件：\n");
        for (String path : templateFiles) {
            prompt.append("- ").append(path).append('\n');
        }
        prompt.append("\n请按动作协议创建页面与路由。");
        if (transcript != null && !transcript.isBlank()) {
            prompt.append("\n\n之前的步骤与观察结果：\n")
                    .append(trimTail(transcript, maxTranscriptChars));
        }
        prompt.append("\n\n只返回一个 JSON 动作。");
        return prompt.toString();
    }

    public static String repairUser(String requirement, List<String> errors, String transcript,
                                    int maxTranscriptChars) {
        StringBuilder prompt = new StringBuilder();
        prompt.append(PromptSafety.currentTimeLine()).append("\n\n");
        prompt.append("应用需求（").append(PromptSafety.WRAP_NOTE).append("）：\n")
                .append(PromptSafety.wrap("user_requirement",
                        requirement == null ? "" : requirement))
                .append("\n\n");
        prompt.append("Vue 类型检查或构建失败：\n");
        for (String error : errors) {
            prompt.append("- ").append(error).append('\n');
        }
        prompt.append("""
                请用动作读相关文件，修正类型或语法后调用 finish。
                不要修改 package.json、vite.config.ts、tsconfig.json、index.html、src/main.ts。
                """);
        if (transcript != null && !transcript.isBlank()) {
            prompt.append("\n之前的步骤与观察结果：\n")
                    .append(trimTail(transcript, maxTranscriptChars));
        }
        prompt.append("\n只返回一个 JSON 动作。");
        return prompt.toString();
    }

    private static String trimTail(String text, int max) {
        return text.length() > max ? "…" + text.substring(text.length() - max) : text;
    }
}
