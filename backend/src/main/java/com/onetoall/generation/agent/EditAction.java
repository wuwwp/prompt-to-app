package com.onetoall.generation.agent;

/**
 * 模型在编辑循环里的一个动作。每次只做一个动作，位置由平台校验。
 */
public record EditAction(String action, String dir, String path, String query,
                         String search, String replace, String content) {

    public static final String LIST_FILES = "list_files";
    public static final String READ_FILE = "read_file";
    public static final String SEARCH = "search";
    public static final String REPLACE_IN_FILE = "replace_in_file";
    public static final String WRITE_FILE = "write_file";
    public static final String FINISH = "finish";
}
