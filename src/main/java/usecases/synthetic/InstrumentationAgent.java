package usecases.synthetic;

import java.lang.instrument.Instrumentation;

public class InstrumentationAgent {
    private static Instrumentation instrumentation;

    public static void premain (String args, Instrumentation inst) {
        instrumentation = inst;
    }
}
