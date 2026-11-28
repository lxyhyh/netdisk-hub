package com.netdiskhub.pitestprobe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ClassifierTest {

    @Test
    void classifiesNegative() {
        assertEquals("negative", Classifier.classify(-1));
    }

    @Test
    void classifiesZero() {
        assertEquals("zero", Classifier.classify(0));
    }

    @Test
    void classifiesSmall() {
        assertEquals("small", Classifier.classify(9));
    }

    @Test
    void classifiesLarge() {
        assertEquals("large", Classifier.classify(10));
    }

    @Test
    void clampsBothEnds() {
        assertEquals(5, Classifier.clamp(3, 5, 7));
        assertEquals(7, Classifier.clamp(9, 5, 7));
    }

    @Test
    void rejectsInvertedBounds() {
        assertThrows(IllegalArgumentException.class, () -> Classifier.clamp(1, 7, 5));
    }
}
