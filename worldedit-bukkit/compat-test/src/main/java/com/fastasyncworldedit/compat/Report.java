package com.fastasyncworldedit.compat;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

final class Report {

    private record Case(String name, long millis, Throwable failure) {
    }

    private final String suite;
    private final List<Case> cases = new ArrayList<>();

    Report(String suite) {
        this.suite = suite;
    }

    synchronized void add(String name, long millis, Throwable failure) {
        cases.add(new Case(name, millis, failure));
        System.out.println("[compat] " + (failure == null ? "PASS " : "FAIL ") + name + " " + millis + "ms");
        if (failure != null) {
            failure.printStackTrace();
        }
    }

    synchronized void write(Path target) {
        try {
            Files.createDirectories(target.getParent());
            Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
            try (var out = Files.newOutputStream(tmp)) {
                XMLStreamWriter xml = XMLOutputFactory.newFactory().createXMLStreamWriter(out, "UTF-8");
                xml.writeStartDocument("UTF-8", "1.0");
                xml.writeStartElement("testsuite");
                xml.writeAttribute("name", suite);
                xml.writeAttribute("tests", "" + cases.size());
                xml.writeAttribute("failures", "" + cases.stream().filter(c -> c.failure != null).count());
                xml.writeAttribute("errors", "0");
                xml.writeAttribute("skipped", "0");
                for (Case c : cases) {
                    xml.writeStartElement("testcase");
                    xml.writeAttribute("classname", suite);
                    xml.writeAttribute("name", c.name);
                    xml.writeAttribute("time", "" + c.millis / 1000.0);
                    if (c.failure != null) {
                        StringWriter trace = new StringWriter();
                        c.failure.printStackTrace(new PrintWriter(trace));
                        xml.writeStartElement("failure");
                        xml.writeAttribute("message", String.valueOf(c.failure.getMessage()));
                        xml.writeCharacters(trace.toString());
                        xml.writeEndElement();
                    }
                    xml.writeEndElement();
                }
                xml.writeEndElement();
                xml.writeEndDocument();
                xml.close();
            }
            // Atomic, so the harness never reads half a report.
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

}
