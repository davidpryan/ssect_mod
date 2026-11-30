import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClasspathRoots;

import java.io.PrintWriter;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;

import org.junit.platform.engine.TestExecutionResult;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;

/** Minimal JUnit Platform runner: runs every test under the given class directory. */
public final class CoopTestMain {
    public static void main(String[] args) {
        Path root = Paths.get(args[0]);
        LauncherDiscoveryRequestBuilder builder = LauncherDiscoveryRequestBuilder.request();
        if (args.length > 1 && !args[1].isBlank()) {
            for (String name : args[1].split(",")) {
                builder.selectors(selectClass(name.trim()));
            }
        } else {
            builder.selectors(selectClasspathRoots(Set.of(root)));
        }
        LauncherDiscoveryRequest request = builder.build();
        Launcher launcher = LauncherFactory.create();
        SummaryGeneratingListener summary = new SummaryGeneratingListener();
        TestExecutionListener lines = new TestExecutionListener() {
            @Override
            public void executionFinished(TestIdentifier id, TestExecutionResult result) {
                if (!id.isTest()) {
                    if (result.getStatus() == TestExecutionResult.Status.FAILED) {
                        System.out.println("CONTAINER-FAIL " + id.getUniqueId() + " : "
                                + result.getThrowable().map(Throwable::toString).orElse(""));
                    }
                    return;
                }
                String name = id.getUniqueId();
                switch (result.getStatus()) {
                    case SUCCESSFUL -> System.out.println("ok   " + name);
                    case ABORTED -> System.out.println("ABORT " + name);
                    case FAILED -> System.out.println("FAIL " + name + " : "
                            + result.getThrowable().map(Throwable::toString).orElse("").replace('\n', ' '));
                }
            }
        };
        launcher.execute(request, summary, lines);
        TestExecutionSummary s = summary.getSummary();
        s.printTo(new PrintWriter(System.out));
        System.out.println("TOTAL found=" + s.getTestsFoundCount() + " passed=" + s.getTestsSucceededCount()
                + " failed=" + s.getTestsFailedCount() + " aborted=" + s.getTestsAbortedCount()
                + " skipped=" + s.getTestsSkippedCount());
        System.exit(s.getTestsFailedCount() == 0 && s.getContainersFailedCount() == 0 ? 0 : 1);
    }
}
