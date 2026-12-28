package net.hl.build.mvnplugin;

import net.hl.compiler.HL;
import net.hl.compiler.core.HProject;
import net.hl.compiler.core.HTask;
import org.apache.maven.artifact.DependencyResolutionRequiredException;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;

/**
 * Generates the Java of the tests under {@code src/test/hl} and adds it to the test compile roots, so that Maven's compiler and Surefire
 * (JUnit Platform) take over. It runs after the main classes are compiled: the main output is on the class path the tests are resolved against.
 */
@Mojo(
        name = "hl-test",
        threadSafe = true,
        defaultPhase = LifecyclePhase.GENERATE_TEST_SOURCES,
        requiresDependencyResolution = ResolutionScope.TEST
)
public class HLTestMvnPlugin extends AbstractMojo {

    @Parameter(defaultValue = "${project}", required = true, readonly = true)
    private MavenProject project;

    /** the directory of the tests ({@code *.hl}) */
    @Parameter(defaultValue = "${basedir}/src/test/hl")
    private File testSourceDirectory;

    /** where the Java of the tests is generated */
    @Parameter(defaultValue = "${project.build.directory}/generated-test-sources/hl")
    private File testOutputDirectory;

    @Override
    public void execute() throws MojoExecutionException {
        net.thevpc.nuts.Nuts.require("-y");// the compiler runs inside a Nuts workspace (in memory when none is installed)
        if (!testSourceDirectory.isDirectory()) {
            getLog().info("no test under " + testSourceDirectory);
            return;
        }
        List<String> classpath;
        try {
            classpath = project.getTestClasspathElements();
        } catch (DependencyResolutionRequiredException e) {
            throw new MojoExecutionException("Unable to resolve dependencies", e);
        }
        // the classes of an earlier run of the tests are not a library of the tests being compiled
        classpath = new ArrayList<>(classpath);
        classpath.remove(project.getBuild().getTestOutputDirectory());
        List<URL> urls = new ArrayList<>();
        for (String item : classpath) {
            try {
                urls.add(new File(item).toURI().toURL());
            } catch (MalformedURLException e) {
                throw new MojoExecutionException("invalid classpath URL : " + item);
            }
        }
        URLClassLoader classLoader = new URLClassLoader(urls.toArray(new URL[0]), Thread.currentThread().getContextClassLoader());
        HL hl = new HL(classLoader, null);
        for (String item : classpath) {
            hl.addClassPathItem(item);
        }
        // the module descriptor is not a test source: its module class belongs to the main classes
        hl.addSourceFile(testSourceDirectory);
        hl.setProjectRoot(project.getBasedir().getPath());
        hl.setJavaFolder(testOutputDirectory.getPath());
        hl.addTask(HTask.JAVA);
        System.setProperty("hl.skipDeps", "true");// Maven resolved the dependencies: they are on the class path above, not in a header
        HProject p;
        try {
            p = hl.compile();
        } finally {
            System.clearProperty("hl.skipDeps");
        }
        if (!p.isSuccessful()) {
            throw new MojoExecutionException("compilation of the tests failed with " + p.getErrorCount() + " errors.");
        }
        project.addTestCompileSourceRoot(testOutputDirectory.getPath());
    }
}
