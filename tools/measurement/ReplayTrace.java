import com.recoveredfitness.core.domain.ActivityType;
import com.recoveredfitness.core.domain.GeoPoint;
import com.recoveredfitness.core.recording.ActivityAccumulator;
import com.recoveredfitness.core.recording.CalculationPolicy;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Locale;

/** Reads normalized observations on stdin. Emits only aggregate measurements. Compatible with v2 and v3. */
class ReplayTrace {
    public static void main(String[] args) throws Exception {
        var policy = CalculationPolicy.Companion.forActivity(ActivityType.valueOf(args[0]));
        var accumulator = new ActivityAccumulator(policy, false);
        try (var reader = new BufferedReader(new InputStreamReader(System.in))) {
            String row;
            while ((row = reader.readLine()) != null) {
                String[] f = row.split(",", -1);
                accumulator.add(new GeoPoint(Long.parseLong(f[0]), Double.parseDouble(f[1]), Double.parseDouble(f[2]),
                        f[3].isEmpty() ? null : Double.valueOf(f[3]), f[4].isEmpty() ? null : Float.valueOf(f[4]),
                        f[5].isEmpty() ? null : Float.valueOf(f[5])), f.length > 6 && Boolean.parseBoolean(f[6]));
            }
        }
        var m = accumulator.metrics();
        System.out.printf(Locale.ROOT, "%.2f,%.2f,%.1f,%d,%d%n", m.getDistanceMeters(),
                m.getElevationGainMeters(), m.getMovingMillis() / 1000.0, accumulator.getAcceptedCount(),
                accumulator.getRejectedCount());
    }
}
