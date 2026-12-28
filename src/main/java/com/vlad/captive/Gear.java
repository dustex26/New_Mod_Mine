package com.vlad.captive;

import java.util.Arrays;
import net.minecraft.util.RandomSource;

// Все предметы: id предмета совпадает с именем картинки на теле
final class Gear {
    static final String[] IDS = {"tape_gag", "tape_gag_black", "tape_gag_white", "tape_gag_red", "tape_gag_blue", "tape_gag_green", "tape_gag_yellow", "tape_gag_purple", "tape_gag_pink", "tape_gag_cyan", "tape_gag_orange", "tape_gag_silver", "tape_gag_lime", "tape_gag_magenta", "tape_gag_brown", "tape_gag_light_blue", "tape_gag_caution", "tape_gag_clear", "tape_gag_clear_stuff", "cloth_gag", "cloth_gag_black", "cloth_gag_red", "cloth_gag_blue", "cloth_gag_green", "cloth_gag_yellow", "cloth_gag_purple", "cloth_gag_pink", "cloth_gag_cyan", "cloth_gag_orange", "cloth_gag_gray", "cloth_gag_silver", "cloth_gag_lime", "cloth_gag_magenta", "cloth_gag_brown", "cloth_gag_light_blue", "ropes_gag", "ropes_gag_black", "ropes_gag_white", "ropes_gag_red", "ropes_gag_blue", "ropes_gag_green", "ropes_gag_yellow", "ropes_gag_purple", "ropes_gag_pink", "ropes_gag_cyan", "ropes_gag_orange", "ropes_gag_gray", "ropes_gag_silver", "ropes_gag_lime", "ropes_gag_magenta", "ropes_gag_light_blue", "wrap_gag", "ropes", "ropes_black", "ropes_white", "ropes_red", "ropes_blue", "ropes_green", "ropes_yellow", "ropes_purple", "ropes_pink", "ropes_cyan", "ropes_orange", "ropes_gray", "ropes_silver", "ropes_lime", "ropes_magenta", "ropes_light_blue", "duct_tape", "duct_tape_black", "duct_tape_white", "duct_tape_red", "duct_tape_blue", "duct_tape_green", "duct_tape_yellow", "duct_tape_purple", "duct_tape_pink", "duct_tape_cyan", "duct_tape_orange", "duct_tape_silver", "duct_tape_lime", "duct_tape_magenta", "duct_tape_brown", "duct_tape_light_blue", "duct_tape_caution", "duct_tape_clear", "blindfold_cloth", "blindfold_cloth_white", "blindfold_cloth_red", "blindfold_cloth_blue", "blindfold_cloth_green", "blindfold_cloth_yellow", "blindfold_cloth_purple", "blindfold_cloth_pink", "blindfold_cloth_cyan", "blindfold_cloth_orange", "blindfold_cloth_gray", "blindfold_cloth_silver", "blindfold_cloth_lime", "blindfold_cloth_magenta", "blindfold_cloth_brown", "blindfold_cloth_light_blue", "blindfold_mask", "blindfold_mask_white", "blindfold_mask_red", "blindfold_mask_blue", "blindfold_mask_green", "blindfold_mask_yellow", "blindfold_mask_purple", "blindfold_mask_pink", "blindfold_mask_cyan", "blindfold_mask_orange", "blindfold_mask_gray", "blindfold_mask_silver", "blindfold_mask_lime", "blindfold_mask_magenta", "blindfold_mask_brown", "blindfold_mask_light_blue"};

    static String kind(String id) {
        return id.startsWith("blindfold") ? "blind" : id.contains("gag") ? "gag" : "bind";
    }

    static String random(RandomSource random, String prefix) {
        String[] found = Arrays.stream(IDS)
            .filter(i -> i.startsWith(prefix) && kind(i).equals(kind(prefix))).toArray(String[]::new);
        return found[random.nextInt(found.length)];
    }
}
