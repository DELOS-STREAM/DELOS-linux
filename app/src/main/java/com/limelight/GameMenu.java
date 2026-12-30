package com.limelight;

import com.limelight.utils.SpecialKeys;

import java.util.ArrayList;
import java.util.List;

/** The key combinations the stream menu sends. */
public class GameMenu {

    public static class MenuOption {
        private final String label;
        private final Runnable runnable;

        public MenuOption(String label, Runnable runnable) {
            this.label = label;
            this.runnable = runnable;
        }

        // Delos: read by the Delos stream menu
        public String getLabel() {
            return label;
        }

    }

    private final DelosStreamActivity game;


    public GameMenu(DelosStreamActivity game) {
        this.game = game;
    }

    private void sendKeys(short[] keys) {
        game.getKeyHandler().sendKeys(keys);
    }

    public void run(MenuOption option) {
        if (option.runnable != null) {
            option.runnable.run();
        }
    }

    // Delos: the key combinations are also offered by the Delos stream menu (StreamMenu); the list is shared with DELOS for Linux
    public List<MenuOption> specialKeyOptions() {
        List<MenuOption> options = new ArrayList<>();
        for (SpecialKeys.Combination combination : SpecialKeys.combinations(game)) {
            options.add(new MenuOption(combination.getLabel(), () -> sendKeys(combination.getKeys())));
        }
        return options;
    }

}
