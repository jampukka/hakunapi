package fi.nls.hakunapi.proj.jhe;

import jdk.incubator.vector.DoubleVector;
import jdk.incubator.vector.VectorShuffle;
import jdk.incubator.vector.VectorSpecies;

/**
 * What the SIMD stages share: the species they work in, the block size below which
 * they are not worth entering, reading and writing the caller's (x, y, x, y, ...)
 * layout in place, and the split of a block between the lane passes and the scalar code.
 *
 * Coordinates move between the interleaved layout and one coordinate per lane by two
 * contiguous loads or stores and a two-vector rearrange. A gather or scatter through an
 * index map would read better, but C2 makes a scatter an instruction only on AVX-512:
 * elsewhere, as on AVX2-only cloud machines, it runs lane by lane and allocates.
 */
public class JHeSimd {

    public static final VectorSpecies<Double> SPECIES = DoubleVector.SPECIES_PREFERRED;

    static final int LANES = SPECIES.length();

    /**
     * Point count from which a stage uses the lanes; below it the scalar code runs. The lanes cost
     * the same for one point as for LANES of them. Measured on a laptop (AVX-512), 3067 to 4326, a
     * block of 5 points: JHS-197 7.0 us scalar, 1.1 us in lanes. One point is a draw.
     */
    public static final int MIN_POINTS = 3;

    // A remainder shorter than the lanes, filled up. A thread's stages use it one at a time
    private static final ThreadLocal<double[]> PAD = ThreadLocal.withInitial(() -> new double[2 * LANES]);

    // Math.toDegrees and Math.toRadians as plain multiplications, so the lanes need
    // no call at all. Same constants those methods use.
    static final double RAD_TO_DEG = 180.0 / Math.PI;
    static final double DEG_TO_RAD = Math.PI / 180.0;

    // Two-vector shuffles between the caller's interleaved (x, y, x, y, ...) and one coordinate
    // per lane. Source indexes of LANES and up select from the second vector of rearrange
    private static final VectorShuffle<Double> EVEN = VectorShuffle.fromOp(SPECIES, i -> 2 * i);
    private static final VectorShuffle<Double> ODD = VectorShuffle.fromOp(SPECIES, i -> 2 * i + 1);
    private static final VectorShuffle<Double> ZIP_LO = VectorShuffle.fromOp(SPECIES,
            i -> i % 2 == 0 ? i / 2 : LANES + i / 2);
    private static final VectorShuffle<Double> ZIP_HI = VectorShuffle.fromOp(SPECIES,
            i -> i % 2 == 0 ? LANES / 2 + i / 2 : LANES + LANES / 2 + i / 2);

    private JHeSimd() {
        // Block init
    }

    /** The x of the LANES points of interleaved coordinates starting at xy[o]. */
    static DoubleVector x(double[] xy, int o) {
        return DoubleVector.fromArray(SPECIES, xy, o).rearrange(EVEN, DoubleVector.fromArray(SPECIES, xy, o + LANES));
    }

    /** The y of the LANES points of interleaved coordinates starting at xy[o]. */
    static DoubleVector y(double[] xy, int o) {
        return DoubleVector.fromArray(SPECIES, xy, o).rearrange(ODD, DoubleVector.fromArray(SPECIES, xy, o + LANES));
    }

    /** Writes LANES points, x and y interleaved, starting at xy[o]. */
    static void store(DoubleVector x, DoubleVector y, double[] xy, int o) {
        x.rearrange(ZIP_LO, y).intoArray(xy, o);
        x.rearrange(ZIP_HI, y).intoArray(xy, o + LANES);
    }

    /**
     * A stage that runs the lane passes, in order, over a block of MIN_POINTS points or more, and
     * scalar over a shorter one. The remainder beyond the last whole lane is run in a padded copy.
     * Each pass must accept any multiple of LANES points.
     *
     * A projection is several passes rather than one loop because C2 compiles a loop body into
     * one unit with a node budget (NodeCountInliningCutoff); past it, calls stop being inlined
     * and every vector handed to one is boxed. The passes are called from the one call site
     * in run. A projection has three, called equally often, so the site is megamorphic with no
     * dominant receiver and C2 does not inline them: each pass is compiled, and kept within the
     * budget, on its own. With two, C2 would inline both back into one unit.
     */
    static JHeStage split(JHeStage scalar, JHeStage... passes) {
        return (xy, off, n) -> {
            if (n < MIN_POINTS) {
                scalar.apply(xy, off, n);
                return;
            }
            int whole = n - n % LANES;
            if (whole > 0) {
                run(passes, xy, off, whole);
            }
            int rest = n - whole;
            if (rest > 0) {
                // Filled with the last point: a value the passes are known to take
                double[] pad = PAD.get();
                int from = off + 2 * whole;
                System.arraycopy(xy, from, pad, 0, 2 * rest);
                for (int i = 2 * rest; i < pad.length; i += 2) {
                    pad[i] = pad[2 * rest - 2];
                    pad[i + 1] = pad[2 * rest - 1];
                }
                run(passes, pad, 0, LANES);
                System.arraycopy(pad, 0, xy, from, 2 * rest);
            }
        };
    }

    private static void run(JHeStage[] passes, double[] xy, int off, int n) {
        for (int i = 0; i < passes.length; i++) {
            passes[i].apply(xy, off, n);
        }
    }

}
