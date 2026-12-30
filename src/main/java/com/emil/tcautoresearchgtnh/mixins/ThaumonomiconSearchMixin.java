package com.emil.tcautoresearchgtnh.mixins;

import java.util.Locale;

import net.glease.tc4tweak.modules.researchBrowser.ThaumonomiconIndexSearcher;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import com.emil.tcautoresearchgtnh.client.PinyinIndex;

/**
 * 扩展 Thaumcraft4Tweaks 的魔导手册搜索：在原有文本匹配之外，
 * 额外匹配研究名称的拼音（全拼两种 ü 写法 + 首字母）。
 * 目标类属于 Thaumcraft4Tweaks，用 @Pseudo 标注：未安装 TC4Tweaks 时本 mixin 自动跳过。
 */
@Pseudo
@Mixin(value = ThaumonomiconIndexSearcher.class, remap = false)
public abstract class ThaumonomiconSearchMixin {

    @Redirect(
        method = "buildEntryList",
        at = @At(
            value = "INVOKE",
            target = "Ljava/lang/String;contains(Ljava/lang/CharSequence;)Z",
            remap = false),
        remap = false)
    private static boolean tcautores$contains(String receiver, CharSequence query) {
        String q = query.toString().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return true;
        }
        String text = receiver.toLowerCase(Locale.ROOT);
        if (text.contains(q)) {
            return true;
        }
        String[] forms = PinyinIndex.forms(receiver);
        return forms[0].contains(q) || forms[1].contains(q) || forms[2].contains(q);
    }
}
