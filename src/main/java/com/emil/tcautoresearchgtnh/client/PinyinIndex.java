package com.emil.tcautoresearchgtnh.client;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import com.emil.tcautoresearchgtnh.TCAutoResearchGTNH;

/**
 * 内置汉字拼音索引，用于研究目录的拼音搜索。
 * 每个汉字取最常用读音（无声调，ü 记作 v），支持全拼与首字母匹配。
 */
public final class PinyinIndex {

    private static final String DICT_PATH = "/assets/tcautoresearchgtnh/pinyin_index.txt";

    private static Map<Character, String> pinyinByChar;
    private static final Map<String, String[]> cache = new HashMap<>();

    private PinyinIndex() {
    }

    /**
     * 返回文本的三种可匹配形式：{全拼（ü 作 v）, 全拼（ü 作 u）, 首字母串}。
     * 非汉字字符按小写原样保留。
     */
    public static synchronized String[] forms(String text) {
        if (text == null || text.isEmpty()) {
            return new String[] {"", "", ""};
        }
        String[] cached = cache.get(text);
        if (cached != null) {
            return cached;
        }
        ensureLoaded();
        StringBuilder fullV = new StringBuilder(text.length() * 4);
        StringBuilder fullU = new StringBuilder(text.length() * 4);
        StringBuilder initials = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            String p = pinyinByChar == null ? null : pinyinByChar.get(c);
            if (p != null) {
                fullV.append(p);
                fullU.append(p.replace('v', 'u'));
                initials.append(p.charAt(0));
            } else {
                String lower = String.valueOf(c).toLowerCase(Locale.ROOT);
                fullV.append(lower);
                fullU.append(lower);
                initials.append(lower);
            }
        }
        String[] result = {fullV.toString(), fullU.toString(), initials.toString()};
        cache.put(text, result);
        return result;
    }

    private static void ensureLoaded() {
        if (pinyinByChar != null) {
            return;
        }
        Map<Character, String> map = new HashMap<>();
        try (InputStream in = PinyinIndex.class.getResourceAsStream(DICT_PATH)) {
            if (in != null) {
                try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.length() >= 3 && line.charAt(1) == ' ') {
                            map.put(line.charAt(0), line.substring(2).trim());
                        }
                    }
                }
            }
        } catch (Exception e) {
            TCAutoResearchGTNH.LOG.warn("Failed to load pinyin dictionary", e);
        }
        pinyinByChar = map;
    }
}
