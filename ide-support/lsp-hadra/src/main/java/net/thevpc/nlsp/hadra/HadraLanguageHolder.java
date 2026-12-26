package net.thevpc.nlsp.hadra;

import net.hl.compiler.core.HadraLanguage;

/**
 * One HadraLang parser context shared by the plugin. The class loader is passed
 * explicitly because inside the host the thread context class loader does not
 * see plugin dependencies (HadraLang/Jeep jars).
 */
final class HadraLanguageHolder {

    private static final HadraLanguage LANGUAGE = new HadraLanguage(HadraLanguageHolder.class.getClassLoader());

    private HadraLanguageHolder() {
    }

    static HadraLanguage get() {
        return LANGUAGE;
    }
}
