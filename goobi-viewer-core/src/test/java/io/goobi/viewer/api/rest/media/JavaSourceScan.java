/*
 * This file is part of the Goobi viewer - a content presentation and management
 * application for digitized objects.
 *
 * Visit these websites for more information.
 *          - http://www.intranda.com
 *          - http://digiverso.com
 *
 * This program is free software; you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation; either version 2 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE.
 * See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <http://www.gnu.org/licenses/>.
 */
package io.goobi.viewer.api.rest.media;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Reads Java source files of the main code for the architecture tests of the media file resolution.
 *
 * <p>Comments and the contents of string and character literals are blanked out, so that searches only hit code. Methods are found with a
 * regular expression over the blanked code; this is good enough for the conventionally formatted sources of this project.
 */
final class JavaSourceScan {

    /** Root of the main Java sources, relative to the module directory. */
    static final Path MAIN_SOURCES = Path.of("src/main/java");

    private static final Pattern METHOD_DECLARATION =
            Pattern.compile("[\\w\\]>?]\\s+(\\w+)\\s*\\((?:[^()]++|\\((?:[^()]++|\\([^()]*+\\))*+\\))*+\\)\\s*(?:throws\\s+[\\w.,\\s]+)?\\{");
    private static final Set<String> NOT_METHOD_NAMES = Set.of("if", "for", "while", "switch", "catch", "synchronized", "try", "return", "new");
    private static final Pattern NEW_BEFORE = Pattern.compile("\\bnew\\s+$");

    /**
     * Holds a method found in a source file.
     *
     * @param name method name
     * @param bodyStart offset of the opening brace of the body
     * @param bodyEnd offset of the closing brace of the body
     */
    record MethodSpan(String name, int bodyStart, int bodyEnd) {
    }

    /**
     * Holds a source file with its code blanked out as described in the class documentation.
     *
     * @param file path of the file, relative to {@link #MAIN_SOURCES}
     * @param code blanked code, of the same length as the source
     * @param methods methods of the file, in source order
     */
    record SourceFile(Path file, String code, List<MethodSpan> methods) {

        /**
         * Returns the simple name of the top level class of the file.
         *
         * @return the class name
         */
        String className() {
            String name = file.getFileName().toString();
            return name.substring(0, name.length() - ".java".length());
        }

        /**
         * Returns the fully qualified name of the top level class of the file.
         *
         * @return the class name
         */
        String qualifiedClassName() {
            String name = file.toString().replace(file.getFileSystem().getSeparator(), ".");
            return name.substring(0, name.length() - ".java".length());
        }

        /**
         * Returns the outermost method whose body contains the given offset, so that lambdas and anonymous classes count for their method.
         *
         * @param offset offset in the code
         * @return the method; empty for code outside of methods, such as field initializers
         */
        Optional<MethodSpan> enclosingMethod(int offset) {
            return methods.stream().filter(m -> m.bodyStart() < offset && offset < m.bodyEnd()).findFirst();
        }

        /**
         * Returns the blanked bodies of all methods of the given name.
         *
         * @param name method name
         * @return the bodies, including the braces
         */
        List<String> bodies(String name) {
            return methods.stream().filter(m -> m.name().equals(name)).map(m -> code.substring(m.bodyStart(), m.bodyEnd() + 1)).toList();
        }

        /**
         * Returns the line number of an offset.
         *
         * @param offset offset in the code
         * @return 1-based line number
         */
        int line(int offset) {
            return (int) code.substring(0, offset).chars().filter(c -> c == '\n').count() + 1;
        }
    }

    private JavaSourceScan() {
    }

    /**
     * Reads all Java files below a directory of the main sources.
     *
     * @param directory directory relative to {@link #MAIN_SOURCES}
     * @return the source files
     * @throws IOException if a file cannot be read
     */
    static List<SourceFile> read(String directory) throws IOException {
        List<SourceFile> ret = new ArrayList<>();
        try (Stream<Path> files = Files.walk(MAIN_SOURCES.resolve(directory))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).sorted().toList()) {
                ret.add(parse(MAIN_SOURCES.relativize(file), Files.readString(file, StandardCharsets.UTF_8)));
            }
        }
        return ret;
    }

    /**
     * Reads the Java file of a top level class of the main sources.
     *
     * @param cls class; for a nested class, its top level class is read
     * @return the source file
     * @throws IOException if the file cannot be read
     */
    static SourceFile read(Class<?> cls) throws IOException {
        Class<?> top = cls;
        while (top.getEnclosingClass() != null) {
            top = top.getEnclosingClass();
        }
        Path file = Path.of(top.getName().replace('.', '/') + ".java");
        return parse(file, Files.readString(MAIN_SOURCES.resolve(file), StandardCharsets.UTF_8));
    }

    /**
     * Blanks a Java source and finds its methods.
     *
     * @param file path of the file, relative to {@link #MAIN_SOURCES}
     * @param source Java source
     * @return the source file
     */
    static SourceFile parse(Path file, String source) {
        String code = blank(source);
        List<MethodSpan> methods = new ArrayList<>();
        Matcher matcher = METHOD_DECLARATION.matcher(code);
        while (matcher.find()) {
            String name = matcher.group(1);
            if (NOT_METHOD_NAMES.contains(name) || NEW_BEFORE.matcher(code.substring(Math.max(0, matcher.start(1) - 20), matcher.start(1))).find()) {
                continue;
            }
            int open = matcher.end() - 1;
            methods.add(new MethodSpan(name, open, closingBrace(code, open)));
        }
        return new SourceFile(file, code, methods);
    }

    private static int closingBrace(String code, int open) {
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return code.length() - 1;
    }

    /**
     * Replaces comments and the contents of string, text block and character literals by spaces, keeping line breaks and offsets.
     *
     * @param source Java source
     * @return the blanked code
     */
    static String blank(String source) {
        StringBuilder ret = new StringBuilder(source);
        int i = 0;
        int n = source.length();
        while (i < n) {
            char c = source.charAt(i);
            if (source.startsWith("//", i)) {
                int end = source.indexOf('\n', i);
                i = blankRange(ret, i, end < 0 ? n : end);
            } else if (source.startsWith("/*", i)) {
                int end = source.indexOf("*/", i + 2);
                i = blankRange(ret, i, end < 0 ? n : end + 2);
            } else if (source.startsWith("\"\"\"", i)) {
                int end = source.indexOf("\"\"\"", i + 3);
                blankRange(ret, i + 3, end < 0 ? n : end);
                i = end < 0 ? n : end + 3;
            } else if (c == '"' || c == '\'') {
                int end = i + 1;
                while (end < n && source.charAt(end) != c && source.charAt(end) != '\n') {
                    end += source.charAt(end) == '\\' ? 2 : 1;
                }
                blankRange(ret, i + 1, Math.min(end, n));
                i = end + 1;
            } else {
                i++;
            }
        }
        return ret.toString();
    }

    private static int blankRange(StringBuilder code, int start, int end) {
        for (int i = start; i < end; i++) {
            if (code.charAt(i) != '\n') {
                code.setCharAt(i, ' ');
            }
        }
        return end;
    }
}
