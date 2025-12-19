
/**
 * file: src/main/java/com/logtool/AppMain.java
 * 说明：程序入口，判断运行环境
 */
package com.logtool;

import com.logtool.ui.CliInterface;
import com.logtool.ui.GuiInterface;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.GraphicsEnvironment;

public class AppMain {
    private static final Logger logger = LoggerFactory.getLogger(AppMain.class);

    public static void main(String[] args) {
        logger.info("Application starting...");

        // 检测是否在无头环境（Linux无界面 或 显式指定）
        boolean isHeadless = GraphicsEnvironment.isHeadless();

        if (args.length > 0 && args[0].equalsIgnoreCase("--cli")) {
            isHeadless = true;
        }

        if (isHeadless) {
            logger.info("Running in CLI mode.");
            new CliInterface().start();
        } else {
            logger.info("Running in GUI mode.");
            new GuiInterface().start();
        }
    }
}
