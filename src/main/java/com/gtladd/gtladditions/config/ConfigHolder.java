package com.gtladd.gtladditions.config;

import com.gtladd.gtladditions.GTLAdditions;
import dev.toma.configuration.Configuration;
import dev.toma.configuration.config.Config;
import dev.toma.configuration.config.Configurable;
import dev.toma.configuration.config.format.ConfigFormats;

@Config(id = GTLAdditions.MOD_ID)
public class ConfigHolder {

    public static ConfigHolder INSTANCE;
    private static final Object LOCK = new Object();

    public static void init() {
        synchronized (LOCK) {
            if (INSTANCE == null) {
                INSTANCE = Configuration.registerConfig(ConfigHolder.class, ConfigFormats.yaml()).getConfigInstance();
            }
        }
    }

    @Configurable
    @Configurable.Comment("config.gtladditions.option.machineMode.comment")
    public GTLAddMachineMode machineMode = GTLAddMachineMode.EXTREME_MODE;
    @Configurable
    @Configurable.Range(min = 5, max = 200)
    public int limitDuration = 20;
    @Configurable
    @Configurable.Range(min = 1, max = 1200)
    public int spawnRefreshInterval = 200;
    @Configurable
    @Configurable.Comment("config.gtladditions.option.truncateJadeOutputs.comment")
    public boolean truncateJadeOutputs = true;
    @Configurable
    @Configurable.Range(min = 10, max = 50)
    @Configurable.Comment("config.gtladditions.option.jadeOutputLimit.comment")
    public int jadeOutputLimit = 20;
}
