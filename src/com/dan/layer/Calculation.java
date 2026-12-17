package com.dan.layer;

import java.util.List;

import com.dan.raster.Step;

/**
 * Eine Formel des Rasterrechners mit den Rastern, die sie benutzt. Sie hängt
 * nicht an den Ebenen, aus denen sie entstand: Die dürfen sich ändern oder
 * verschwinden.
 *
 * @param unit     Einheit des Ergebnisses oder leer
 * @param grid     Nummer des Operanden, auf dessen Zellen gerechnet wird
 * @param operands in der Reihenfolge, in der die Formel sie nennt; dahinter vielleicht noch einer, der nur die Zellen vorgibt
 */
public record Calculation(String formula, String unit, int grid, List<Operand> operands) {

    /**
     * Ein Raster der Formel.
     *
     * @param name  so heißt es darin, etwa {@code a} oder {@code b4}
     * @param band  ab 0
     * @param steps der Rechenweg vom Band dorthin
     */
    public record Operand(String name, Layer.Source source, int band, List<Step> steps) {
        public Operand {
            steps = List.copyOf(steps);
        }
    }

    public Calculation {
        operands = List.copyOf(operands);
        if (operands.isEmpty() || grid < 0 || grid >= operands.size()) {
            throw new IllegalArgumentException("Die Formel braucht wenigstens ein Raster");
        }
    }
}
