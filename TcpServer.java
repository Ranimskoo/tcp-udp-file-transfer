import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Locale;

/**
 * Server penerima file berbasis TCP Socket (single-client per sesi).
 * Cara menjalankan: java TcpServer [port]
 * Port default: 5000
 */
public class TcpServer {

    private static final int DEFAULT_PORT = 5000;
    private static final int BUFFER_SIZE = 4096;
    private static final String OUTPUT_DIR = "received";

    public static void main(String[] args) {
        int port = DEFAULT_PORT;

        if (args.length >= 1) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                System.err.println("[ERROR] Port harus berupa angka. Contoh: java TcpServer 5000");
                return;
            }
        }

        // Pastikan folder penyimpanan hasil transfer tersedia
        File outDir = new File(OUTPUT_DIR);
        if (!outDir.exists()) {
            outDir.mkdirs();
        }

        // Bind ServerSocket ke port TCP yang ditentukan
        try (ServerSocket serverSocket = new ServerSocket(port)) {
            System.out.println("==================================================");
            System.out.println("[TCP SERVER] Aktif dan mendengarkan di port " + port);
            System.out.println("[TCP SERVER] File diterima akan disimpan di folder: " + OUTPUT_DIR + "/");
            System.out.println("[TCP SERVER] Tekan Ctrl+C untuk menghentikan server.");
            System.out.println("==================================================");

            // Loop menerima satu koneksi client per waktu
            while (true) {
                System.out.println("\n[TCP SERVER] Menunggu koneksi client...");

                // accept() memblokir eksekusi hingga 3-way handshake TCP selesai
                try (Socket clientSocket = serverSocket.accept();
                     DataInputStream in = new DataInputStream(clientSocket.getInputStream())) {

                    String clientAddr = clientSocket.getInetAddress().getHostAddress()
                            + ":" + clientSocket.getPort();
                    System.out.println("[TCP SERVER] Terhubung dengan client: " + clientAddr);

                    // 1. Baca metadata file yang dikirim client
                    String rawFileName = in.readUTF();
                    long expectedSize = in.readLong();
                    String senderHash = in.readUTF();

                    // Ambil nama file saja (menghindari path traversal)
                    String safeFileName = new File(rawFileName).getName();
                    File outputFile = new File(outDir, "tcp_" + safeFileName);

                    System.out.println("[TCP SERVER] Menerima file: " + safeFileName
                            + " (" + expectedSize + " byte)");

                    // 2. Baca aliran byte isi file hingga ukuran terpenuhi
                    byte[] buffer = new byte[BUFFER_SIZE];
                    long totalReceived = 0;

                    long startTime = System.nanoTime();
                    try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                        while (totalReceived < expectedSize) {
                            int remaining = (int) Math.min(buffer.length, expectedSize - totalReceived);
                            int bytesRead = in.read(buffer, 0, remaining);
                            if (bytesRead == -1) {
                                System.err.println("[PERINGATAN] Koneksi terputus sebelum seluruh file diterima.");
                                break;
                            }
                            fos.write(buffer, 0, bytesRead);
                            totalReceived += bytesRead;
                        }
                        fos.flush();
                    }
                    long elapsedNanos = System.nanoTime() - startTime;

                    // 3. Hitung metrik performa dan verifikasi integritas SHA-256
                    double elapsedMs = elapsedNanos / 1_000_000.0;
                    double throughputMbps = HashUtil.mbps(totalReceived, elapsedNanos);
                    String receiverHash = HashUtil.sha256(outputFile);

                    boolean isMatch = (totalReceived == expectedSize)
                            && senderHash.equalsIgnoreCase(receiverHash);
                    String status = isMatch ? "COCOK" : "TIDAK COCOK";

                    // 4. Cetak laporan hasil dan baris CSV
                    System.out.println("==================================================");
                    System.out.println("HASIL PENERIMAAN FILE (TCP)");
                    System.out.println("==================================================");
                    System.out.println("Protokol       : TCP");
                    System.out.println("Nama File      : " + safeFileName);
                    System.out.println("Ukuran File    : " + expectedSize + " byte (diterima: " + totalReceived + " byte)");
                    System.out.printf(Locale.US, "Waktu Transfer : %.2f ms%n", elapsedMs);
                    System.out.printf(Locale.US, "Throughput     : %.2f Mbps%n", throughputMbps);
                    System.out.println("Paket          : N/A (TCP byte-stream; amati segmen di Wireshark)");
                    System.out.println("Packet Loss    : 0.00% (TCP menjamin pengiriman andal)");
                    System.out.println("Hash Pengirim  : " + senderHash);
                    System.out.println("Hash Penerima  : " + receiverHash);
                    System.out.println("Status Hash    : " + status);
                    System.out.println("Disimpan ke    : " + outputFile.getPath());
                    System.out.printf(Locale.US, "CSV: TCP,%s,%d,%.2f,%.2f,N/A,N/A,0.00,%s%n",
                            safeFileName, totalReceived, elapsedMs, throughputMbps, status);
                    System.out.println("==================================================");

                } catch (IOException e) {
                    System.err.println("[ERROR] Gagal menangani transfer dari client: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("[ERROR] Gagal membuka ServerSocket di port " + port + ": " + e.getMessage());
        }
    }
}
