package com.simweaver.rift.admin.term;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.util.List;
import java.util.function.Function;

/**
 * 0.14.7: the setup wizard's questions and menus on a text terminal. It reads lines, so it works in a console,
 * in an IDE's run window and with piped input (the tests script it). In every question:
 *
 * <pre>
 * Enter   keep the value in brackets
 * ?       help for this question
 * &lt;       back to the previous question / menu
 * -       the setting's default (its line is removed)
 * q       leave this part; nothing is written
 * </pre>
 */
public final class Terminal {

    /** {@code <}: back to the previous question or menu. */
    public static final class Back extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public Back() {
            super("back", null, false, false);
        }
    }

    /** {@code q} or the end of the input: leave the part without writing. */
    public static final class Quit extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public Quit() {
            super("quit", null, false, false);
        }
    }

    private final BufferedReader in;
    private final PrintStream out;
    private final Console console;
    private final boolean colour;

    /**
     * @param in      the answers
     * @param out     where questions go
     * @param console for passwords without echo; null: passwords are read as lines
     * @param colour  ANSI colour
     */
    public Terminal(BufferedReader in, PrintStream out, Console console, boolean colour) {
        this.in = in;
        this.out = out;
        this.console = console;
        this.colour = colour;
    }

    /** The process's own terminal: System.console() when there is one, else stdin. */
    public static Terminal system(boolean colour) {
        Console c = System.console();
        BufferedReader r = c != null ? new BufferedReader(c.reader())
                : new BufferedReader(new InputStreamReader(System.in, Charset.defaultCharset()));
        return new Terminal(r, System.out, c, colour);
    }

    public PrintStream out() {
        return out;
    }

    public boolean colour() {
        return colour;
    }

    // ---- output ---------------------------------------------------------------------------------------

    private String paint(String code, String s) {
        return colour ? "\u001b[" + code + "m" + s + "\u001b[0m" : s;
    }

    public void println() {
        out.println();
    }

    public void println(String s) {
        out.println(s);
    }

    public void heading(String s) {
        out.println();
        out.println(paint("1", s));
    }

    public void ok(String s) {
        out.println("  " + paint("32", s));
    }

    public void warn(String s) {
        out.println("  " + paint("33", s));
    }

    public void error(String s) {
        out.println("  " + paint("1;31", s));
    }

    public void dim(String s) {
        out.println(paint("2", s));
    }

    /** A line with colour codes for added (+) and removed (-) lines of a diff. */
    public void diff(String line) {
        if (line.startsWith("+")) {
            out.println(paint("32", line));
        } else if (line.startsWith("-")) {
            out.println(paint("31", line));
        } else {
            out.println(line);
        }
    }

    /** The conventions, shown once. */
    public void conventions() {
        dim("In every question: Enter keeps the value in [brackets], ? help, < back, - the default, q leave without writing.");
    }

    // ---- input ----------------------------------------------------------------------------------------

    private String readLine() {
        try {
            String l = in.readLine();
            if (l == null) {
                throw new Quit();
            }
            return l.trim();
        } catch (IOException e) {
            throw new Quit();
        }
    }

    /**
     * A question with a value.
     *
     * @param question the question
     * @param current  the value now (Enter keeps it); null or empty: none
     * @param help     shown for {@code ?}; may be null
     * @param check    the problem with an answer, or null when it is fine; may be null
     * @return the answer; {@code current} for Enter; null for {@code -} (the default)
     * @throws Back for {@code <}
     * @throws Quit for {@code q} or the end of the input
     */
    public String ask(String question, String current, String help, Function<String, String> check) {
        while (true) {
            out.print(question + (current == null || current.isEmpty() ? "" : " [" + current + "]") + ": ");
            out.flush();
            String a = readLine();
            if (a.isEmpty()) {
                return current;
            }
            if (a.equals("?")) {
                out.println(help == null || help.isEmpty() ? "  (no help for this question)" : "  " + help.replace("\n", "\n  "));
                continue;
            }
            if (a.equals("<")) {
                throw new Back();
            }
            if (a.equals("q") || a.equals("Q")) {
                throw new Quit();
            }
            if (a.equals("-")) {
                return null;
            }
            String p = check == null ? null : check.apply(a);
            if (p != null) {
                warn(p);
                continue;
            }
            return a;
        }
    }

    /** A question that must have an answer (no default: {@code -} is refused). */
    public String require(String question, String current, String help, Function<String, String> check) {
        while (true) {
            String a = ask(question, current, help, check);
            if (a != null && !a.isEmpty()) {
                return a;
            }
            warn("an answer is needed here");
        }
    }

    /** Yes or no. */
    public boolean yesNo(String question, boolean def) {
        while (true) {
            out.print(question + (def ? " [Y/n]: " : " [y/N]: "));
            out.flush();
            String a = readLine().toLowerCase(java.util.Locale.ROOT);
            if (a.isEmpty()) {
                return def;
            }
            if (a.equals("<")) {
                throw new Back();
            }
            if (a.equals("q")) {
                throw new Quit();
            }
            if (a.equals("y") || a.equals("yes") || a.equals("j") || a.equals("ja")) {
                return true;
            }
            if (a.equals("n") || a.equals("no") || a.equals("nej")) {
                return false;
            }
            warn("y or n");
        }
    }

    /**
     * A numbered choice.
     *
     * @param options the choices (shown 1, 2, …)
     * @param def     the choice for Enter (0-based), or -1 for none
     * @return the choice, 0-based
     */
    public int choose(String question, List<String> options, int def) {
        for (int i = 0; i < options.size(); i++) {
            out.println("  " + (i + 1) + "  " + options.get(i));
        }
        while (true) {
            out.print(question + " [1-" + options.size() + (def >= 0 ? ", Enter: " + (def + 1) : "") + "]: ");
            out.flush();
            String a = readLine();
            if (a.isEmpty() && def >= 0) {
                return def;
            }
            if (a.equals("<")) {
                throw new Back();
            }
            if (a.equalsIgnoreCase("q")) {
                throw new Quit();
            }
            try {
                int n = Integer.parseInt(a);
                if (n >= 1 && n <= options.size()) {
                    return n - 1;
                }
            } catch (NumberFormatException e) {
                // asked again
            }
            warn("a number from 1 to " + options.size());
        }
    }

    /**
     * A menu with letter or number keys: {@code keys[i]} chooses {@code labels[i]}.
     *
     * @return the key chosen (lower case)
     */
    public String menu(String question, List<String> keys, List<String> labels) {
        for (int i = 0; i < keys.size(); i++) {
            out.println("  " + pad(keys.get(i), 3) + labels.get(i));
        }
        while (true) {
            out.print(question + ": ");
            out.flush();
            String a = readLine().toLowerCase(java.util.Locale.ROOT);
            if (a.equals("<")) {
                throw new Back();
            }
            if (keys.contains(a)) {
                return a;
            }
            if (a.equals("q")) {
                throw new Quit();
            }
            if (!a.isEmpty()) {
                warn("one of " + String.join(", ", keys));
            }
        }
    }

    /** A password: not echoed on a console. Enter keeps {@code current} (when not null). */
    public String password(String question, boolean keepable) {
        out.print(question + (keepable ? " [Enter: keep]" : "") + ": ");
        out.flush();
        String a;
        if (console != null) {
            char[] c = console.readPassword();
            if (c == null) {
                throw new Quit();
            }
            a = new String(c);
        } else {
            a = readLine();
        }
        return a.isEmpty() && keepable ? null : a;
    }

    /** Waits for Enter. */
    public void pause() {
        out.print("(Enter) ");
        out.flush();
        readLine();
    }

    static String pad(String s, int n) {
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) {
            b.append(' ');
        }
        return b.toString();
    }
}
