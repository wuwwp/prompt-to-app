package com.onetoall.generation.agent;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.ai.ModelGateway;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;

/**
 * 工具循环的动作声明：名称、说明与参数 schema 交给模型 API 做原生调用。
 * 参数校验仍复用 EditActionParser，避免两套规则。
 */
public final class EditTools {

    private static final String PATH = """
            {"type":"string","description":"工作区内的相对路径，例如 src/views/Home.vue"}""";

    private static final String DEPS_PATH = """
            {"type":"string","description":"工作区内的相对路径，例如 src/views/Home.vue；以 @deps/ 开头时读已安装依赖的类型声明（只读）"}""";

    private static final ModelGateway.ToolDescriptor CHECK_TOOL = new ModelGateway.ToolDescriptor(
            "check",
            "在整个工程上跑一次类型检查，返回真实的错误列表；写完一批文件后调用，确认没有错误再 finish",
            """
            {"type":"object","properties":{}}""");

    /** 工具声明是常量：只在平台能力不同的两种组合之间选择，不随每次调用重建。 */
    private static final ModelGateway.ToolDescriptor PLAN_TOOL = new ModelGateway.ToolDescriptor(
            "plan",
            "记录工程契约（仅 Vue 首次生成的第一步使用）：路由表、数据模型、页面清单",
            """
            {"type":"object","properties":{
            "routes":{"type":"array","items":{"type":"object","properties":{
            "path":{"type":"string"},"name":{"type":"string"},"title":{"type":"string"}},
            "required":["path","name"]}},
            "data":{"type":"string","description":"数据结构与存储方式"},
            "pages":{"type":"array","items":{"type":"object","properties":{
            "name":{"type":"string"},"sections":{"type":"array","items":{"type":"string"}},
            "actions":{"type":"array","items":{"type":"string"}}}}}},
            "required":["routes","pages"]}""");

    /** 顺序即契约：先 plan 定契约，最后 finish 收尾，中间读写与自查。 */
    private static final List<ModelGateway.ToolDescriptor> BASE = List.of(
            PLAN_TOOL,
            new ModelGateway.ToolDescriptor("list_files",
                    "列出工作区文件；dir 可选，例如 src/，省略表示全部。dir 以 @deps/ 开头时列出依赖里的类型声明",
                    """
                    {"type":"object","properties":{"dir":{"type":"string","description":"目录前缀，省略表示全部"}}}"""),
            new ModelGateway.ToolDescriptor("read_file",
                    "读取一个文件的完整内容；改文件前必须先读。path 以 @deps/ 开头时读依赖的类型声明",
                    """
                    {"type":"object","properties":{"path":%s},"required":["path"]}"""
                            .formatted(DEPS_PATH)),
            new ModelGateway.ToolDescriptor("search",
                    "搜索文本，返回文件名、行号和上下文；查依赖的导出名、属性名时用 dir=@deps/包名",
                    """
                    {"type":"object","properties":{"query":{"type":"string","description":"要搜索的原文"},
                    "path":{"type":"string","description":"只搜这个文件，可选；可以是 @deps/ 开头的依赖文件"},
                    "dir":{"type":"string","description":"只搜这个目录前缀，可选；@deps/ 开头表示依赖里的类型声明"}},"required":["query"]}"""),
            new ModelGateway.ToolDescriptor("replace_in_file",
                    "把文件中唯一出现的一处原文替换成新内容；search 必须逐字复制且只出现一次",
                    """
                    {"type":"object","properties":{"path":%s,
                    "search":{"type":"string","description":"文件里的原文，必须唯一"},
                    "replace":{"type":"string","description":"替换后的内容"}},
                    "required":["path","search","replace"]}"""
                            .formatted(PATH)),
            new ModelGateway.ToolDescriptor("write_file",
                    "写入或整体重写一个文件；首次创建或大改时使用",
                    """
                    {"type":"object","properties":{"path":%s,
                    "content":{"type":"string","description":"完整文件内容"}},
                    "required":["path","content"]}"""
                            .formatted(PATH)),
            new ModelGateway.ToolDescriptor("write_files",
                    "一次写入多个文件；首次生成多个页面时优先使用，最多 20 个",
                    """
                    {"type":"object","properties":{"files":{"type":"array","maxItems":20,
                    "items":{"type":"object","properties":{"path":%s,
                    "content":{"type":"string","description":"完整文件内容"}},
                    "required":["path","content"]}}},"required":["files"]}"""
                            .formatted(PATH)),
            new ModelGateway.ToolDescriptor("finish",
                    "完成修改，把当前文件交给平台检查；没有改动不要调用",
                    """
                    {"type":"object","properties":{}}""")
    );

    private static final List<ModelGateway.ToolDescriptor> WITH_CHECK = insertCheck(BASE);

    private EditTools() {
    }

    /**
     * @param withCheck 是否提供 check：只有在平台能跑类型检查（Vue 产物）时才有意义
     */
    public static List<ModelGateway.ToolDescriptor> descriptors(boolean withCheck) {
        return withCheck ? WITH_CHECK : BASE;
    }

    /** check 放在 finish 之前，模型的“自查—完成”顺序与提示词一致。 */
    private static List<ModelGateway.ToolDescriptor> insertCheck(
            List<ModelGateway.ToolDescriptor> base) {
        List<ModelGateway.ToolDescriptor> tools = new ArrayList<>();
        for (ModelGateway.ToolDescriptor tool : base) {
            if ("finish".equals(tool.name())) {
                tools.add(CHECK_TOOL);
            }
            tools.add(tool);
        }
        return List.copyOf(tools);
    }

    /** 把原生工具调用还原成平台的动作，参数校验与文本协议共用一套。 */
    public static EditAction toAction(String name, String arguments, ObjectMapper mapper) {
        try {
            JsonNode node = mapper.readTree(
                    arguments == null || arguments.isBlank() ? "{}" : arguments);
            if (!(node instanceof ObjectNode root)) {
                throw new GenerationException("ACTION_INVALID", "工具参数必须是 JSON 对象");
            }
            root.put("action", name);
            return EditActionParser.parse(mapper.writeValueAsString(root), mapper);
        } catch (GenerationException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new GenerationException("ACTION_INVALID", "工具参数不是合法 JSON");
        }
    }
}
