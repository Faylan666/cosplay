package com.cos.common;

import java.io.File;
import java.io.IOException;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;
import org.json.JSONObject;

public class SecurityDefaultsTest {
    private static Element xml(String name) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new File(name)).getDocumentElement();
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        for (String app : Arrays.asList("cos","coss")) {
            Element entry = (Element) xml(app+"/AndroidManifest.xml").getElementsByTagName("application").item(0);
            for (String attr : Arrays.asList("allowBackup","fullBackupContent","usesCleartextTraffic"))
                check("false".equals(entry.getAttribute("android:"+attr)),app+" "+attr);
            check("@xml/data_extraction_rules".equals(entry.getAttribute("android:dataExtractionRules")),app+" backups");
            check("@xml/network_security_config".equals(entry.getAttribute("android:networkSecurityConfig")),app+" network");
        }
        Element backup = xml("common/res/xml/data_extraction_rules.xml");
        for (String type : Arrays.asList("cloud-backup","device-transfer")) {
            Element section = (Element)backup.getElementsByTagName(type).item(0);
            Set<String> required = new HashSet<>(Arrays.asList("root","database","file","sharedpref","external",
                    "device_root","device_database","device_file","device_sharedpref"));
            NodeList exclusions = section.getElementsByTagName("exclude");
            for (int i=0;i<exclusions.getLength();i++) {
                Element rule = (Element) exclusions.item(i);
                if (".".equals(rule.getAttribute("path"))) required.remove(rule.getAttribute("domain"));
            }
            check(required.isEmpty(),type+" missing "+required);
        }
        System.out.println("PASS system backup and device transfer exclusions");
        Element network = xml("common/res/xml/network_security_config.xml");
        Element base = (Element)network.getElementsByTagName("base-config").item(0);
        check("false".equals(base.getAttribute("cleartextTrafficPermitted")),"cleartext default");
        NodeList domains = network.getElementsByTagName("domain");
        Set<String> allowed = new HashSet<>(Arrays.asList("localhost","127.0.0.1","10.0.2.2"));
        for (int i=0;i<domains.getLength();i++) {
            Element domain=(Element)domains.item(i);
            String host=domain.getTextContent().trim();
            check(allowed.remove(host) && "false".equals(domain.getAttribute("includeSubdomains")),host);
            check(ChatApi.canUseBase("http://"+host+":11434/v1",24),host);
            check(!ChatApi.canUseBase("http://"+host+":11434/v1",23),"Android 6 requires HTTPS");
        }
        check(allowed.isEmpty(),"missing local exceptions");
        check("127.0.0.1".equals(ChatApi.endpoint("http://LOCALHOST:8080").getHost()),"loopback");
        check("https://api.deepseek.com/v1/chat/completions".equals(
                ChatApi.endpoint("https://api.deepseek.com/v1/").toString()),"HTTPS path");
        check(ChatApi.isValidBase("https://192.168.1.12:443/v1"),"LAN over TLS");
        for (String url : Arrays.asList("http://api.deepseek.com","http://localhost.example.org",
                "http://192.168.1.12:80","http://localhost@remote.example","http://remote.example@localhost",
                "http://127.0.0.1.example.org","http://127.0.0.1:99999","http://10.0.2.3","file:///tmp/test",
                "https://sample:secret@example.org","https://bad address/?token=secret","http://localhost#fragment")) {
            check(!ChatApi.isValidBase(url),"invalid URL accepted");
            check(ChatApi.ADDRESS_ERROR.equals(ChatApi.testConnection(url,"dummy","test")),"connection preflight");
            try {
                new ChatApi.Request(url,"dummy").execute(new JSONObject(),null);
                throw new AssertionError("legacy address not rejected");
            } catch (IOException rejected) {
                check(ChatApi.ADDRESS_ERROR.equals(rejected.getMessage()),"failed before transport with safe message");
            }
        }
        System.out.println("PASS address validation for settings, test connection and saved addresses");
    }
}
