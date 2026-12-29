/*
 * KotlincLauncher — wrapper around K2JVMCompiler for the offline build pipeline.
 *
 * The kotlin-compiler-embeddable 1.7.20-Beta intellij runtime starts a non-daemon
 * "ApplicationImpl pooled thread"; on modern JDKs (>= 19) the JVM therefore never
 * exits after main() returns — the process hangs in DestroyJavaVM even though the
 * compilation itself has finished and the .class files are written.
 *
 * This launcher runs the compiler on a worker thread, waits for it to finish,
 * reads the real ExitCode and calls Runtime.halt() so the process always exits
 * promptly with the compiler's actual exit status (0 = OK, 1 = compile errors,
 * 2 = internal error / bad arguments).
 */
public class KotlincLauncher {

    public static void main(String[] args) throws Exception {
        final int[] code = {0};
        final Throwable[] err = {null};

        Thread worker = new Thread(null, new Runnable() {
            @Override
            public void run() {
                try {
                    org.jetbrains.kotlin.cli.jvm.K2JVMCompiler compiler =
                            new org.jetbrains.kotlin.cli.jvm.K2JVMCompiler();
                    org.jetbrains.kotlin.cli.common.ExitCode exit =
                            org.jetbrains.kotlin.cli.common.CLITool.Companion
                                    .doMainNoExit(compiler, args);
                    code[0] = exit.getCode();
                } catch (Throwable e) {
                    err[0] = e;
                    code[0] = 2;
                }
            }
        }, "kotlinc-main", 1024L * 1024L * 1024L);

        worker.start();
        worker.join();

        if (err[0] != null) {
            err[0].printStackTrace();
        }
        Runtime.getRuntime().halt(code[0]);
    }
}
