import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Client pengirim file berbasis UDP DatagramSocket.
 * SENGAJA tanpa ACK dan tanpa retransmisi agar karakteristik best-effort UDP teramati.
 * Cara menjalankan: java UdpClient <ip> <port> <file> [delay-ms]
 * Contoh: java UdpClient 192.168.1.10 5001 test10mb.bin 0
 */
public class UdpClient {

    private static final int PAYLOAD_SIZE = 1024;
    private static final int SEQ_METADATA = 0;
    private static final int SEQ_END = -1;

    public static void main(String[] args) {
        if (args.length < 3) {
            System.out.println("Penggunaan: java UdpClient <ip> <port> <file> [delay-ms]");
            System.out.println("Contoh    : java UdpClient 192.168.1.10 5001 test10mb.bin 0");
            return;
        }

        String serverIp = args[0];
        int port;
        try {
            port = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            System.err.println("[ERROR] Port harus berupa angka.");
            return;
        }

        File file = new File(args[2]);
        if (!file.exists() || !file.isFile()) {
            System.err.println("[ERROR] File tidak ditemukan: " + args[2]);
            return;
        }

        long delayMs = 0;
        if (args.length >= 4) {
            try {
                delayMs = Long.parseLong(args[3]);
                if (delayMs < 0) {
                    System.err.println("[ERROR] delay-ms tidak boleh negatif.");
                    return;
                }
            } catch (NumberFormatException e) {
                System.err.println("[ERROR] delay-ms harus berupa angka (milidetik).");
                return;
            }
        }

        long fileSize = file.length();
        int totalChunks = (int) ((fileSize + PAYLOAD_SIZE - 1) / PAYLOAD_SIZE);

        // Hitung SHA-256 SEBELUM timer dimulai
        String fileHash;
        try {
            System.out.println("[UDP CLIENT] Menghitung SHA-256 file lokal...");
            fileHash = HashUtil.sha256(file);
        } catch (IOException e) {
            System.err.println("[ERROR] Gagal membaca file untuk menghitung hash: " + e.getMessage());
            return;
        }

        InetAddress serverAddress;
        try {
            serverAddress = InetAddress.getByName(serverIp);
        } catch (UnknownHostException e) {
            System.err.println("[ERROR] Alamat IP/host tidak valid: " + serverIp);
            return;
        }

        // UDP bersifat connectionless: tidak ada handshake sebelum pengiriman paket
        try (DatagramSocket socket = new DatagramSocket();
             FileInputStream fis = new FileInputStream(file)) {

            System.out.println("[UDP CLIENT] Mengirim ke " + serverIp + ":" + port
                    + " -> " + file.getName() + " (" + fileSize + " byte, "
                    + totalChunks + " paket, delay=" + delayMs + " ms)");

            // 1. Kirim paket metadata (seq = 0)
            ByteArrayOutputStream metaStream = new ByteArrayOutputStream();
            DataOutputStream metaOut = new DataOutputStream(metaStream);
            metaOut.writeInt(SEQ_METADATA);
            metaOut.writeUTF(file.getName());
            metaOut.writeLong(fileSize);
            metaOut.writeInt(totalChunks);
            metaOut.writeUTF(fileHash);
            metaOut.flush();

            byte[] metaBytes = metaStream.toByteArray();
            DatagramPacket metaPacket = new DatagramPacket(metaBytes, metaBytes.length, serverAddress, port);
            socket.send(metaPacket);

            // Beri jeda singkat agar server selesai menyiapkan array chunk sebelum data masuk
            Thread.sleep(10);

            // 2. Kirim paket data (4 byte seq + maksimal 1024 byte payload), tanpa ACK/retransmisi
            byte[] fileBuffer = new byte[PAYLOAD_SIZE];
            int seq = 1;
            int bytesRead;

            long startTime = System.nanoTime();
            while ((bytesRead = fis.read(fileBuffer)) != -1) {
                ByteArrayOutputStream dataStream = new ByteArrayOutputStream(4 + bytesRead);
                DataOutputStream dataOut = new DataOutputStream(dataStream);
                dataOut.writeInt(seq);
                dataOut.write(fileBuffer, 0, bytesRead);
                dataOut.flush();

                byte[] packetBytes = dataStream.toByteArray();
                DatagramPacket dataPacket = new DatagramPacket(packetBytes, packetBytes.length, serverAddress, port);
                socket.send(dataPacket);

                seq++;
                if (delayMs > 0) {
                    Thread.sleep(delayMs);
                }
            }
            long elapsedNanos = System.nanoTime() - startTime;

            // 3. Kirim paket END (seq = -1) sebagai penanda selesai
            ByteArrayOutputStream endStream = new ByteArrayOutputStream(4);
            DataOutputStream endOut = new DataOutputStream(endStream);
            endOut.writeInt(SEQ_END);
            endOut.flush();

            byte[] endBytes = endStream.toByteArray();
            DatagramPacket endPacket = new DatagramPacket(endBytes, endBytes.length, serverAddress, port);
            socket.send(endPacket);

            double elapsedMs = elapsedNanos / 1_000_000.0;
            double throughputMbps = HashUtil.mbps(fileSize, elapsedNanos);

            System.out.println("==================================================");
            System.out.println("RINGKASAN PENGIRIMAN FILE (UDP)");
            System.out.println("==================================================");
            System.out.println("Tujuan         : " + serverIp + ":" + port);
            System.out.println("Nama File      : " + file.getName());
            System.out.println("Ukuran File    : " + fileSize + " byte");
            System.out.println("Total Paket    : " + totalChunks + " paket data (+metadata & END)");
            System.out.println("Delay/Paket    : " + delayMs + " ms");
            System.out.println("Hash SHA-256   : " + fileHash);
            System.out.printf(Locale.US, "Waktu Kirim    : %.2f ms%n", elapsedMs);
            System.out.printf(Locale.US, "Throughput     : %.2f Mbps%n", throughputMbps);
            System.out.println("Catatan        : Pengiriman tanpa ACK & tanpa retransmisi (best-effort).");
            System.out.println("==================================================");

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.err.println("[ERROR] Pengiriman UDP terinterupsi.");
        } catch (IOException e) {
            System.err.println("[ERROR] Gagal mengirim file via UDP: " + e.getMessage());
        }
    }
}
