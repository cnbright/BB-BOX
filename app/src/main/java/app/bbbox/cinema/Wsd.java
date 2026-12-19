package app.bbbox.cinema;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.StringReader;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import javax.xml.parsers.SAXParserFactory;

/** WS-Discovery companion to DNS-SD. Only accept computer advertisements for our own query.
 * Never dereference XAddrs, metadata links or any endpoint supplied in a reply. */
final class Wsd {
    private static final String ADDRESSING="http://schemas.xmlsoap.org/ws/2004/08/addressing";
    private static final String DISCOVERY="http://schemas.xmlsoap.org/ws/2005/04/discovery";
    private static final String COMPUTER="http://schemas.microsoft.com/windows/pub/2005/07";
    static final int LIMIT = 32768;

    private Wsd() {}

    static byte[] query(String id) {
        String xml = """
                <s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope"
                 xmlns:a="http://schemas.xmlsoap.org/ws/2004/08/addressing"
                 xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery"
                 xmlns:wsdp="http://schemas.xmlsoap.org/ws/2006/02/devprof">
                 <s:Header>
                  <a:Action>http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</a:Action>
                  <a:MessageID>%s</a:MessageID>
                  <a:To>urn:schemas-xmlsoap-org:ws:2005:04:discovery</a:To>
                 </s:Header>
                 <s:Body><d:Probe><d:Types>wsdp:Device</d:Types></d:Probe></s:Body>
                </s:Envelope>
                """;
        return String.format(java.util.Locale.ROOT,xml,id).getBytes(StandardCharsets.UTF_8);
    }

    static boolean sameLink(InetAddress local, int length, InetAddress other) {
        if (local == null || other == null || length <= 0 || other.isLoopbackAddress()
                || other.isAnyLocalAddress() || other.isMulticastAddress()) return false;
        byte[] a=local.getAddress(), b=other.getAddress();
        if (a.length!=b.length || length>a.length*8) return false;
        for (int i=0;i<a.length && length>0;i++, length-=8) {
            int mask=0xff << (8-Math.min(8,length));
            if (((a[i]^b[i]) & mask)!=0) return false;
        }
        return true;
    }

    static boolean isComputer(byte[] bytes, int size, String id) {
        if (bytes==null || size<=0 || size>LIMIT || size>bytes.length) return false;
        String text=new String(bytes,0,size,StandardCharsets.UTF_8);
        // A WS-Discovery datagram does not require DTDs or entity declarations.
        if (text.contains("<!") || text.indexOf('\0')>=0 || !text.contains(id)) return false;
        try {
            SAXParserFactory factory=SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            Reply r=new Reply(id);
            factory.newSAXParser().parse(new InputSource(new StringReader(text)),r);
            return r.related && r.action && r.computer;
        } catch (Exception invalid) { return false; }
    }

    private static final class Reply extends DefaultHandler {
        final String id;
        final StringBuilder content=new StringBuilder();
        final Set<String> computerTypes=new HashSet<>();
        boolean related, action, computer;
        int depth, matchDepth;
        Reply(String id) { this.id=id; }

        @Override public InputSource resolveEntity(String publicId,String systemId) throws SAXException {
            throw new SAXException("External XML is unsupported");
        }

        @Override public void startPrefixMapping(String prefix,String uri) {
            if (COMPUTER.equals(uri)) computerTypes.add(prefix.isEmpty() ? "Computer" : prefix+":Computer");
        }

        @Override public void startElement(String uri,String name,String qname,Attributes attributes) throws SAXException {
            if (++depth>24) throw new SAXException("Unexpected WS-Discovery depth");
            if (DISCOVERY.equals(uri) && "ProbeMatch".equals(name)) matchDepth=depth;
            content.setLength(0);
        }

        @Override public void characters(char[] chars,int from,int count) {
            content.append(chars,from,count);
        }

        @Override public void endElement(String uri,String name,String qname) {
            String value=content.toString().trim();
            if (ADDRESSING.equals(uri)) {
                if ("RelatesTo".equals(name)) related=id.equals(value);
                if ("Action".equals(name)) action=(DISCOVERY+"/ProbeMatches").equals(value);
            } else if (DISCOVERY.equals(uri) && "Types".equals(name) && matchDepth>0 && depth==matchDepth+1) {
                for (String type:value.split("\\s+")) if (computerTypes.contains(type)) computer=true;
            }
            if (depth--==matchDepth) matchDepth=0;
            content.setLength(0);
        }
    }
}
