package io.zershyan.sccore.datagen.lang;

import io.zershyan.sccore.datagen.util.ConfigLangEntry;

import java.util.ArrayList;
import java.util.List;

public class SCCConfigLang extends SCCLang {
    private static final List<FinalEntry<String>> TranslatableLang = new ArrayList<>();
    public static final ConfigLangEntry EnableExample = entry("enableExample", "Enable SCCore Code Example", "开启SCCore的代码示例");
    public static final ConfigLangEntry RealFirstPerson = entry("real_first_person", "True First Person", "真实第一人称");

    //type
    public static final ConfigLangEntry DevelopmentConfig = entry("developmentConfig", "Development Config", "开发环境配置");

    private static ConfigLangEntry entry(String name, String enUs, String zhCn) {
        ConfigLangEntry langEntry = new ConfigLangEntry(name);
        TranslatableLang.add(new FinalEntry<>(langEntry.key(), enUs, zhCn));
        return langEntry;
    }

    @Override
    protected List<Entry> init(List<Entry> entries) {
        entries.addAll(TranslatableLang);
        return entries;
    }
}
