package com.onetoall.generation.agent;

import com.onetoall.common.exception.GenerationException;
import com.onetoall.generation.ai.ModelGateway;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * 工具循环的动作声明：名称、说明与参数 schema 交给模型 API 做原生调用。
 * 参数校验仍复用 EditActionParser，避免两套规则。
 */
public final class EditTools {

    private static final String PATH = """
            {"type":"string","description":"工作区内的相对路径，例如 src/views/Home.vue"}""";

    public static final List<ModelGateway.ToolDescriptor> DESCRIPTORS = List.of(
            new ModelGateway.ToolDescriptor("list_files",
                    "列出工作区文件；dir 可选，例如 src/，省略表示全部",
                    """
                    {"type":"object","properties":{"dir":{"type":"string","description":"目录前缀，省略表示全部"}}}"""),
            new ModelGateway.ToolDescriptor("read_file",
                    "读取一个文件的完整内容；改文件前必须先读",
                    """
                    {"type":"object","properties":{"path":%s},"required":["path"]}"""
                            .formatted(PATH)),
            new ModelGateway.ToolDescriptor("search",
                    "在工作区搜索文本，返回文件名、行号和上下文",
                    """
                    {"type":"object","properties":{"query":{"type":"string","description":"要搜索的原文"},
                    "path":{"type":"string","description":"只搜这个文件，可选"},
                    "dir":{"type":"string","description":"只搜这个目录前缀，可选"}},"required":["query"]}"""),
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
                    {"type":"object","properties":{}}"""),
            new ModelGateway.ToolDescriptor("plan",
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
                    "required":["routes","pages"]}""")
    );

    private EditTools() {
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
