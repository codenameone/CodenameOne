import org.junit.platform.launcher.*;
import org.junit.platform.launcher.core.*;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectPackage;

/** Runs every JUnit Platform test in package bench in this one JVM and prints the totals. */
public class RunTests {
    public static void main(String[] a) {
        LauncherDiscoveryRequest rq = LauncherDiscoveryRequestBuilder.request().selectors(selectPackage("bench")).build();
        SummaryGeneratingListener l = new SummaryGeneratingListener();
        LauncherFactory.create().execute(rq, l);
        System.out.println("tests found=" + l.getSummary().getTestsFoundCount() + " ok=" + l.getSummary().getTestsSucceededCount() + " failed=" + l.getSummary().getTestsFailedCount());
        if (l.getSummary().getTestsFailedCount() > 0 || l.getSummary().getTestsFoundCount() != 5) System.exit(1);
        System.exit(0); // non-daemon backend threads would keep the JVM alive
    }
}
