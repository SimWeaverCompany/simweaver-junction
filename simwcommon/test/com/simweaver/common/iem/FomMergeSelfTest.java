package com.simweaver.common.iem;

import com.simweaver.common.hla.session.DynamicFom;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 0.14.9 merge leniency: datatypes whose two definitions differ only in the names of the types
 * they are built on (RPR FOM v2's {@code UnsignedInteger32} on {@code RPRunsignedInteger32BE}
 * against another FOM's on {@code HLAinteger32BE} or a basic type of its own), a class repeated
 * in an FDD the RTI returned, and the FDD saved when it cannot be read.
 *
 * <pre>java -cp out/classes:out/test com.simweaver.common.iem.FomMergeSelfTest [&lt;fom root&gt;]</pre>
 */
public final class FomMergeSelfTest {

    private static final String NS = "http://standards.ieee.org/IEEE1516-2010";
    private static int checks;
    private static int failures;

    private FomMergeSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        File fomRoot = new File(args.length > 0 ? args[0] : "simwrift/rtdir/fom").getAbsoluteFile();
        String rpr2 = new File(fomRoot, "ieee1516-2010/RPR_FOM_v2.0_Link16_1516-2010.xml").getPath();
        equivalentTypes(rpr2);
        repeatedClasses();
        savedFdd();
        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ datatypes

    private static void equivalentTypes(String rpr2) throws Exception {
        // another FOM builds UnsignedInteger32 on the signed HLA basic type (1516-2010 has no unsigned one)
        InformationExchangeModel m = load(Arrays.asList(rpr2, module("Other", "",
                simple("UnsignedInteger32", "HLAinteger32BE"))), new IemOptions());
        check("RPR v2 + UnsignedInteger32 on HLAinteger32BE loads", m != null);
        if (m != null) {
            SimpleDataType u = m.getDataType("UnsignedInteger32", SimpleDataType.class);
            check("the first definition (RPR's) is kept", u != null
                    && "RPRunsignedInteger32BE".equals(u.getRepresentationName()));
            check("a warning names the signed vs unsigned difference",
                    has(m.getWarnings(), "UnsignedInteger32", "signed vs unsigned"));
        }
        // ... or on an unsigned basic type of its own with the same size and byte order
        m = load(Arrays.asList(rpr2, module("Other", "", basic("OtherUnsignedInteger32BE", 32, "Big",
                "Integer in the range [0, 2^32 - 1]") + simple("UnsignedInteger32", "OtherUnsignedInteger32BE"))),
                new IemOptions());
        check("RPR v2 + UnsignedInteger32 on an own unsigned basic type loads", m != null);
        check("... with a 'same encoding' warning", m != null && has(m.getWarnings(), "UnsignedInteger32",
                "the same encoding"));
        // the other module loaded first: its definition is kept
        m = load(Arrays.asList(module("Other", "", simple("UnsignedInteger32", "HLAinteger32BE")), rpr2),
                new IemOptions());
        check("the other order loads too, keeping the first", m != null && "HLAinteger32BE".equals(
                m.getDataType("UnsignedInteger32", SimpleDataType.class).getRepresentationName()));

        // a different size stays an error
        String err = loadError(Arrays.asList(rpr2, module("Other", "", simple("UnsignedInteger32",
                "HLAinteger16BE"))), new IemOptions());
        check("a different size stays an error", err != null && err.contains("representation 'HLAinteger16BE'"));
        // ... and so does a different byte order
        err = loadError(Arrays.asList(rpr2, module("Other", "", simple("UnsignedInteger32", "HLAinteger32LE"))),
                new IemOptions());
        check("a different byte order stays an error", err != null && err.contains("UnsignedInteger32"));
        // switched off: any difference is an error, as before 0.14.9
        err = loadError(Arrays.asList(rpr2, module("Other", "", simple("UnsignedInteger32", "HLAinteger32BE"))),
                new IemOptions().setEquivalentDatatypes(false));
        check("with setEquivalentDatatypes(false) it is an error", err != null
                && err.contains("representation 'HLAinteger32BE' vs 'RPRunsignedInteger32BE'"));

        // records: field types that encode the same way are accepted, other field names are not
        String recA = record("Pair", field("a", "HLAinteger32BE") + field("b", "HLAfloat64BE"));
        String recB = basic("MyInt32BE", 32, "Big", "Integer in the range [-2^31, 2^31 - 1]")
                + record("Pair", field("a", "MyInt32BE") + field("b", "HLAfloat64BE"));
        m = load(Arrays.asList(module("A", "", recA), module("B", "", recB)), new IemOptions());
        check("a record whose field types encode the same way loads", m != null
                && has(m.getWarnings(), "Pair", "the same encoding"));
        err = loadError(Arrays.asList(module("A", "", recA), module("B", "",
                record("Pair", field("a", "HLAinteger32BE") + field("c", "HLAfloat64BE")))), new IemOptions());
        check("a record with another field name stays an error", err != null && err.contains("field #2"));

        // enumerations on equivalent representations: the enumerators still merge
        m = load(Arrays.asList(module("A", "", enumerated("Colour", "HLAinteger32BE", "Red", 1)),
                module("B", "", basic("MyInt32BE", 32, "Big", "Integer in the range [-2^31, 2^31 - 1]")
                        + enumerated("Colour", "MyInt32BE", "Blue", 2))), new IemOptions());
        EnumeratedDataType colour = m == null ? null : m.getDataType("Colour", EnumeratedDataType.class);
        check("an enumeration on an equivalent representation loads with both enumerators",
                colour != null && colour.getEnumerators().size() == 2);
    }

    // ------------------------------------------------------------------ classes

    private static void repeatedClasses() throws Exception {
        String twice = module("FDD", objects(
                objectClass("Thing", attribute("A", "HLAinteger32BE"))
                        + objectClass("Thing", attribute("B", "HLAfloat64BE"))
                        + objectClass("Thing", attribute("A", "HLAinteger32BE"))), "");
        String err = loadError(Collections.singletonList(twice), new IemOptions());
        check("a repeated class is an error in a FOM module", err != null
                && err.contains("'HLAobjectRoot.Thing' is defined twice in the same module"));
        InformationExchangeModel m = load(Collections.singletonList(twice),
                new IemOptions().setMergeRepeatedClasses(true));
        ObjectClass thing = m == null ? null : m.getObjectClass("HLAobjectRoot.Thing");
        check("with setMergeRepeatedClasses(true) it loads", thing != null);
        check("... with the attributes of every copy", thing != null && thing.getAttribute("A") != null
                && thing.getAttribute("B") != null && thing.getDeclaredAttributes().size() == 2);
        check("... and a warning naming the class", m != null && has(m.getWarnings(), "HLAobjectRoot.Thing",
                "more than once"));

        String conflicting = module("FDD", objects(
                objectClass("Thing", attribute("A", "HLAinteger32BE"))
                        + objectClass("Thing", attribute("A", "HLAfloat64BE"))), "");
        err = loadError(Collections.singletonList(conflicting), new IemOptions().setMergeRepeatedClasses(true));
        check("copies that contradict each other stay an error", err != null && err.contains("conflicts"));

        // a repeated subclass under a repeated parent, and the root repeated
        String nested = module("FDD", "<objects><objectClass><name>HLAobjectRoot</name>"
                + objectClass("Base", objectClass("Leaf", attribute("A", "HLAinteger32BE")))
                + "</objectClass><objectClass><name>HLAobjectRoot</name>"
                + objectClass("Base", objectClass("Leaf", attribute("B", "HLAinteger32BE")))
                + "</objectClass></objects>", "");
        m = load(Collections.singletonList(nested), new IemOptions().setMergeRepeatedClasses(true));
        ObjectClass leaf = m == null ? null : m.getObjectClass("HLAobjectRoot.Base.Leaf");
        check("repeated roots and nested classes combine", leaf != null && leaf.getAttribute("A") != null
                && leaf.getAttribute("B") != null);

        // the FDD path does this by itself
        InformationExchangeModel d = DynamicFom.toModel(twice, false);
        check("DynamicFom.toModel accepts a repeated class", d != null && d.getObjectClass("HLAobjectRoot.Thing")
                .getAttribute("B") != null);
    }

    private static void savedFdd() throws Exception {
        Path folder = Files.createTempDirectory("fdd");
        String bad = module("FDD", objects(objectClass("Thing", attribute("A", "NoSuchType"))), "");
        DynamicFom.setFailedFddFolder(folder);
        try {
            String msg = null;
            try {
                DynamicFom.toModel(bad, false, "datasource-My DS");
            } catch (IemException e) {
                msg = e.getMessage();
            }
            Path f = folder.resolve("fdd-datasource-My_DS.xml");
            check("a failed FDD is saved", Files.isRegularFile(f)
                    && new String(Files.readAllBytes(f), StandardCharsets.UTF_8).equals(bad));
            check("... and the error says where", msg != null && msg.contains(f.toAbsolutePath().toString())
                    && msg.contains("NoSuchType"));
            String ok = module("FDD", objects(objectClass("Thing", attribute("A", "HLAinteger32BE"))), "");
            DynamicFom.toModel(ok, false, "datasource-other");
            check("a readable FDD is not saved", !Files.exists(folder.resolve("fdd-datasource-other.xml")));
        } finally {
            DynamicFom.setFailedFddFolder(null);
        }
        String msg = null;
        try {
            DynamicFom.toModel(bad, false, "x");
        } catch (IemException e) {
            msg = e.getMessage();
        }
        check("without a folder nothing is saved", msg != null && !msg.contains("saved as"));
    }

    // ------------------------------------------------------------------ helpers

    private static InformationExchangeModel load(List<String> foms, IemOptions o) {
        try {
            return InformationExchangeModel.fromHlaEvolved(foms, o);
        } catch (IemException e) {
            System.out.println("    (unexpected) " + e.getMessage());
            return null;
        }
    }

    private static String loadError(List<String> foms, IemOptions o) {
        try {
            InformationExchangeModel.fromHlaEvolved(foms, o);
            return null;
        } catch (IemException e) {
            return e.getMessage();
        }
    }

    private static boolean has(List<String> lines, String... parts) {
        for (String l : lines) {
            boolean all = true;
            for (String p : parts) {
                all &= l.contains(p);
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    private static String module(String name, String objects, String dataTypes) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><objectModel xmlns=\"" + NS + "\">"
                + "<modelIdentification><name>" + name + "</name><type>FOM</type><version>1</version>"
                + "</modelIdentification>" + objects
                + (dataTypes.isEmpty() ? "" : "<dataTypes>" + dataTypes + "</dataTypes>") + "</objectModel>";
    }

    private static String objects(String classes) {
        return "<objects><objectClass><name>HLAobjectRoot</name>" + classes + "</objectClass></objects>";
    }

    private static String objectClass(String name, String body) {
        return "<objectClass><name>" + name + "</name><sharing>PublishSubscribe</sharing>" + body + "</objectClass>";
    }

    private static String attribute(String name, String type) {
        return "<attribute><name>" + name + "</name><dataType>" + type + "</dataType><updateType>Static"
                + "</updateType><updateCondition>NA</updateCondition><ownership>NoTransfer</ownership><sharing>"
                + "PublishSubscribe</sharing><transportation>HLAreliable</transportation><order>Receive</order>"
                + "</attribute>";
    }

    private static String basic(String name, int size, String endian, String interpretation) {
        return "<basicDataRepresentations><basicData><name>" + name + "</name><size>" + size + "</size>"
                + "<interpretation>" + interpretation + "</interpretation><endian>" + endian + "</endian>"
                + "<encoding>" + size + "-bit integer</encoding></basicData></basicDataRepresentations>";
    }

    private static String simple(String name, String representation) {
        return "<simpleDataTypes><simpleData><name>" + name + "</name><representation>" + representation
                + "</representation><units>NA</units><resolution>1</resolution><accuracy>NA</accuracy>"
                + "</simpleData></simpleDataTypes>";
    }

    private static String enumerated(String name, String representation, String item, int value) {
        return "<enumeratedDataTypes><enumeratedData><name>" + name + "</name><representation>" + representation
                + "</representation><enumerator><name>" + item + "</name><value>" + value + "</value></enumerator>"
                + "</enumeratedData></enumeratedDataTypes>";
    }

    private static String record(String name, String fields) {
        return "<fixedRecordDataTypes><fixedRecordData><name>" + name + "</name><encoding>HLAfixedRecord</encoding>"
                + fields + "</fixedRecordData></fixedRecordDataTypes>";
    }

    private static String field(String name, String type) {
        return "<field><name>" + name + "</name><dataType>" + type + "</dataType></field>";
    }

    private static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
        }
        System.out.println((ok ? "ok    " : "FAIL  ") + what);
    }
}
