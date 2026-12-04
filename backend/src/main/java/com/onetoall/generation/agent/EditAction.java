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

    public static EditAction list(String dir) {
        return new EditAction(LIST_FILES, dir, null, null, null, null, null);
    }

    public static EditAction read(String path) {
        return new EditAction(READ_FILE, null, path, null, null, null, null);
    }

    public static EditAction search(String dir, String path, String query) {
        return new EditAction(SEARCH, dir, path, query, null, null, null);
    }

    public static EditAction replace(String path, String search, String replacement) {
        return new EditAction(REPLACE_IN_FILE, null, path, null, search, replacement, null);
    }

    public static EditAction write(String path, String content) {
        return new EditAction(WRITE_FILE, null, path, null, null, null, content);
    }

    public static EditAction finish() {
        return new EditAction(FINISH, null, null, null, null, null, null);
    }
}
