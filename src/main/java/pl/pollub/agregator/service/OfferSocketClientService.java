package pl.pollub.agregator.service;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Service;
import pl.pollub.agregator.entity.Offer;
import pl.pollub.agregator.security.VigenereCipher;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OfferSocketClientService implements CommandLineRunner {

    private static final String DELIMITER = ";";

    private final OfferService offerService;

    @Value("${offer.server.host:localhost}")
    private String host;

    @Value("${offer.server.port:9090}")
    private int port;

    @Value("${offer.server.vigenere-key:megatajnyklucz}")
    private String vigenereKey;

    @Override
    public void run(String... args) {
        importOffersFromServer();
    }

    public void importOffersFromServer() {
        List<Offer> offersToImport = new ArrayList<>();

        try (Socket socket = new Socket(host, port);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {

            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                String decryptedLine = VigenereCipher.decrypt(line, vigenereKey);
                String[] parts = decryptedLine.split(DELIMITER, 2);
                String title = parts.length > 0 ? parts[0].trim() : "";
                String location = parts.length > 1 ? parts[1].trim() : "Remote";

                if (!title.isBlank()) {
                    offersToImport.add(Offer.builder()
                            .title(title)
                            .location(location)
                            .isActive(true)
                            .build());
                }
            }

            List<Offer> saved = offerService.importOffers(offersToImport);
            System.out.println("Imported " + saved.size() + " offers from server " + host + ":" + port);
        } catch (IOException e) {
            System.err.println("Could not connect to offer server (" + host + ":" + port + "): " + e.getMessage());
        }
    }
}
