package com.onetoall.generation.agent;

import java.util.List;

/**
 * 模型在编辑循环里的一个动作。每次执行一个动作，位置由平台校验。
 * write_files 一次提交多个文件，减少写多个页面时的模型往返。
 */
public record EditAction(String action, String dir, String path, String query,
                         String search, String replace, String content,
                         List<FileWrite> writes) {

    public record FileWrite(String path, String content) {
    }

    public static final String PLAN = "plan";
    public static final String LIST_FILES = "list_files";
    public static final String READ_FILE = "read_file";
    public static final String SEARCH = "search";
    public static final String REPLACE_IN_FILE = "replace_in_file";
    public static final String WRITE_FILE = "write_file";
    public static final String WRITE_FILES = "write_files";
    public static final String CHECK = "check";
    public static final String FINISH = "finish";

    public EditAction(String action, String dir, String path, String query, String search,
                      String replace, String content) {
        this(action, dir, path, query, search, replace, content, null);
    }

    /** 第一步产出的工程契约（路由表、数据模型、页面清单），之后每一步都原样带进提示词。 */
    public static EditAction plan(String contract) {
        return new EditAction(PLAN, null, null, null, null, null, contract);
    }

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

    public static EditAction writeAll(List<FileWrite> writes) {
        return new EditAction(WRITE_FILES, null, null, null, null, null, null, writes);
    }

    /** 在循环里主动跑一次类型检查，拿到平台看到的真实诊断，而不是等到 finish 才被打回。 */
    public static EditAction check() {
        return new EditAction(CHECK, null, null, null, null, null, null);
    }

    public static EditAction finish() {
        return new EditAction(FINISH, null, null, null, null, null, null);
    }
}
