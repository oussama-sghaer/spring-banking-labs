package io.github.oussamasghaer.labs.l10;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import io.github.oussamasghaer.labs.l10.soap.SoapApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.w3c.dom.Document;

/** API style 3: SOAP 1.1 with Spring-WS, contract src/main/resources/ws/balance.wsdl + balance-types.xsd. */
@SpringBootTest(classes = SoapApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "spring.main.web-application-type=servlet")
class SoapCheck {

    static final String NS = "https://ledgerflow.example/ws/balance";
    static final String SOAP_NS = "http://schemas.xmlsoap.org/soap/envelope/";

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void assets(DynamicPropertyRegistry registry) {
        ApiLab.register(registry);
    }

    @Test
    void get_balance_returns_the_balance_from_the_assets() throws Exception {
        var response = call("ACC-000003");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        Document doc = parse(response.body());
        assertThat(text(doc, NS, "accountId")).isEqualTo("ACC-000003");
        assertThat(text(doc, NS, "iban")).isEqualTo("FR0299990186999386774964990");
        assertThat(Long.parseLong(text(doc, NS, "balanceMinor"))).isEqualTo(ApiLab.expected().get("ACC-000003").balanceMinor());
        assertThat(text(doc, NS, "currency")).isEqualTo("EUR");
        assertThat(Integer.parseInt(text(doc, NS, "transactionCount"))).isEqualTo(17);
    }

    @Test
    void unknown_account_is_a_client_soap_fault() throws Exception {
        var response = call("ACC-999999");

        assertThat(response.statusCode()).as(response.body()).isEqualTo(500);   // SOAP 1.1: faults travel with HTTP 500
        Document doc = parse(response.body());
        assertThat(text(doc, null, "faultcode")).as("faultcode").endsWith("Client");
        assertThat(text(doc, null, "faultstring")).contains("ACC-999999");
    }

    @Test
    void request_that_breaks_the_xsd_is_rejected_before_your_endpoint() throws Exception {
        var response = call("12345");   // AccountId pattern is ACC-[0-9]{6}

        assertThat(response.statusCode()).as(response.body()).isEqualTo(500);
        Document doc = parse(response.body());
        assertThat(text(doc, null, "faultcode")).endsWith("Client");
        assertThat(text(doc, null, "faultstring")).as("PayloadValidatingInterceptor message").containsIgnoringCase("validat");
    }

    @Test
    void wsdl_is_published() throws Exception {
        var response = ApiLab.get("http://localhost:" + port + "/ws/balance.wsdl", "text/xml");

        assertThat(response.statusCode()).isEqualTo(200);
        Document doc = parse(response.body());
        assertThat(doc.getDocumentElement().getLocalName()).isEqualTo("definitions");
        assertThat(doc.getDocumentElement().getAttribute("targetNamespace")).isEqualTo(NS);
        assertThat(response.body()).contains("GetBalance");
    }

    private java.net.http.HttpResponse<String> call(String accountId) throws Exception {
        String envelope = """
                <soapenv:Envelope xmlns:soapenv="%s" xmlns:b="%s">
                  <soapenv:Header/>
                  <soapenv:Body><b:GetBalanceRequest><b:accountId>%s</b:accountId></b:GetBalanceRequest></soapenv:Body>
                </soapenv:Envelope>""".formatted(SOAP_NS, NS, accountId);
        return ApiLab.post("http://localhost:" + port + "/ws", "text/xml; charset=utf-8", envelope, Map.of("SOAPAction", "\"\""));
    }

    private static Document parse(String xml) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try {
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (org.xml.sax.SAXException e) {
            throw new AssertionError("response is not XML: " + xml, e);
        }
    }

    private static String text(Document doc, String namespace, String localName) {
        var nodes = namespace == null ? doc.getElementsByTagNameNS("*", localName) : doc.getElementsByTagNameNS(namespace, localName);
        assertThat(nodes.getLength()).as("element " + localName + " in " + doc.getDocumentElement().getTextContent()).isPositive();
        return nodes.item(0).getTextContent().trim();
    }
}
