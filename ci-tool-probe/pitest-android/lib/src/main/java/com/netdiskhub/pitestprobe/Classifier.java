package com.netdiskhub.pitestprobe;

/** 探针目标类：刻意带分支，方便变异测试产生可杀掉与不可杀掉的变异体。 */
public final class Classifier {

    private Classifier() {
    }

    public static String classify(int value) {
        if (value < 0) {
            return "negative";
        }
        if (value == 0) {
            return "zero";
        }
        if (value < 10) {
            return "small";
        }
        return "large";
    }

    public static int clamp(int value, int low, int high) {
        if (low > high) {
            throw new IllegalArgumentException("low must not exceed high");
        }
        return Math.max(low, Math.min(high, value));
    }
}
