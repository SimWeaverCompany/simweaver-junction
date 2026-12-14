package com.simweaver.rift.api;

import com.simweaver.common.hla.decoders.DecodedValue;
import com.simweaver.common.hla.decoders.HlaDataDecoder;
import com.simweaver.common.iem.ClassAttribute;
import com.simweaver.common.iem.InformationExchangeModel;
import com.simweaver.rift.datasources.dis.RprCodec;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 0.14.8: an object's label: the NETN Callsign when it is set, else the RPR Marking, else the
 * instance name; decoded with the delivered RPR v2 + NETN v4 FOM, as a datasource would.
 *
 * <pre>java -cp out/classes:out/test com.simweaver.rift.api.LabelSelfTest   (from the repository root)</pre>
 */
public final class LabelSelfTest {

    private static int checks;
    private static int failures;

    private LabelSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        File root = new File("simwrift/rtdir/fom/ieee1516-2010");
        List<String> foms = new ArrayList<String>();
        foms.add(new File(root, "RPR_FOM_v2.0_Link16_1516-2010.xml").getPath());
        for (String n : new String[] {"NETN-BASE", "NETN-ENTITY"}) {
            foms.add(new File(root, "netn4-hla3/" + n + ".xml").getPath());
        }
        InformationExchangeModel m = InformationExchangeModel.fromHlaEvolved(foms);
        HlaDataDecoder dec = new HlaDataDecoder(m, HlaDataDecoder.defaultOptionsFor(m).build());
        String cls = "HLAobjectRoot.BaseEntity.PhysicalEntity.Platform.Aircraft.TankerAircraft";
        ClassAttribute marking = m.getClassAttribute(cls, "Marking");
        ClassAttribute callsign = m.getClassAttribute(cls, "Callsign");
        check("a NETN subclass has Marking and Callsign", marking != null && callsign != null);
        if (marking == null || callsign == null) {
            done();
        }

        Member mk = member(dec, marking, RprCodec.marking(1, ascii("TANKER 1")));
        Member cs = member(dec, callsign, unicode("SHELL 21"));
        Member empty = member(dec, callsign, unicode(""));
        Member blank = member(dec, callsign, unicode("   "));
        check("the Callsign decodes to its text: " + cs.v.text(), cs.v.text().contains("SHELL 21"));

        check("Marking only: the Marking", "TANKER 1".equals(RiftJson.labelOf(view(null, mk))));
        check("Callsign only: the Callsign", "SHELL 21".equals(RiftJson.labelOf(view(null, cs))));
        check("both: the Callsign", "SHELL 21".equals(RiftJson.labelOf(view(null, cs, mk))));
        check("an empty Callsign: the Marking", "TANKER 1".equals(RiftJson.labelOf(view(null, empty, mk))));
        check("a blank Callsign: the Marking", "TANKER 1".equals(RiftJson.labelOf(view(null, blank, mk))));
        check("neither: the instance name", "HLAobject_7".equals(RiftJson.labelOf(view(null))));
        check("a label of the view wins", "Own".equals(RiftJson.labelOf(view("Own", cs, mk))));
        check("the chip target uses it", "SHELL 21".equals(RiftJson.target(view(null, cs, mk)).get("label")));
        check("a change of the Callsign or the Marking changes the label",
                RiftJson.affectsLabel(Arrays.asList("Spatial", "Callsign")) && RiftJson.affectsLabel(Collections.singleton("Marking"))
                        && !RiftJson.affectsLabel(Arrays.asList("Spatial", "EntityType")));
        done();
    }

    private static void done() {
        System.out.println(checks + " checks, " + failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }

    static byte[] ascii(String s) {
        byte[] b = new byte[11];
        byte[] t = s.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(t, 0, b, 0, Math.min(11, t.length));
        return b;
    }

    /** HLAunicodeString: a 32-bit count and UTF-16 big-endian characters. */
    static byte[] unicode(String s) {
        byte[] c = s.getBytes(StandardCharsets.UTF_16BE);
        return ByteBuffer.allocate(4 + c.length).putInt(s.length()).put(c).array();
    }

    static Member member(HlaDataDecoder dec, ClassAttribute a, byte[] data) {
        DecodedValue v = dec.decodeAttribute(a, data, System.currentTimeMillis());
        return new Member(a.getName(), DecodedValueNode.of(v));
    }

    static RiftObjectView view(String label, Member... members) {
        Map<String, Member> attrs = new LinkedHashMap<String, Member>();
        for (Member x : members) {
            attrs.put(x.name, x);
        }
        return new RiftObjectView() {
            @Override public String externalId() { return "7"; }
            @Override public String instanceName() { return "HLAobject_7"; }
            @Override public String label() { return label; }
            @Override public String classNameQ() { return "HLAobjectRoot.BaseEntity"; }
            @Override public Instant discovered() { return Instant.EPOCH; }
            @Override public Instant lastUpdated() { return Instant.EPOCH; }
            @Override public long rev() { return 1; }
            @Override public long updateCount() { return 1; }
            @Override public Map<String, ? extends RiftMemberView> attributes() { return attrs; }
        };
    }

    static final class Member implements RiftMemberView {
        final String name;
        final ValueNode v;

        Member(String name, ValueNode v) {
            this.name = name;
            this.v = v;
        }

        @Override public String name() { return name; }
        @Override public String datatype() { return ""; }
        @Override public Instant lastUpdated() { return Instant.EPOCH; }
        @Override public ValueNode value() { return v; }
        @Override public String rawHex() { return null; }
        @Override public int rawSize() { return 0; }
    }

    private static void check(String what, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL " + what);
        }
    }
}
