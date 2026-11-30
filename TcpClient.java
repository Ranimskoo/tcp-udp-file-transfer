import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Client pengirim file berbasis TCP Socket.
 * Cara menjalankan: java TcpClient <ip> <port> <file>
 * Contoh: java TcpClient 192.168.1.10 5000 test10mb.bin
 */
public class TcpClient {

    private static final int BUFFER_SIZE = 4096;

    public static void main(String[] args) {
        if (args.length < 3) {
            System.out.println("Penggunaan: java TcpClient <ip> <port> <file>");
            System.out.println("Contoh    : java TcpClient 192.168.1.10 5000 test10mb.bin");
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

        long fileSize = file.length();

        // Hitung SHA-256 SEBELUM timer dimulai agar waktu hashing tidak bercampur dengan waktu transfer
        String fileHash;
        try {
            System.out.println("[TCP CLIENT] Menghitung SHA-256 file lokal...");
            fileHash = HashUtil.sha256(file);
        } catch (IOException e) {
            System.err.println("[ERROR] Gagal membaca file untuk menghitung hash: " + e.getMessage());
            return;
        }

        System.out.println("[TCP CLIENT] Menghubungkan ke " + serverIp + ":" + port + "...");

        // connect() melakukan 3-way handshake TCP (SYN -> SYN-ACK -> ACK) ke server
        try (Socket socket = new Socket(serverIp, port);
             DataOutputStream out = new DataOutputStream(socket.getOutputStream());
             FileInputStream fis = new FileInputStream(file)) {

            System.out.println("[TCP CLIENT] Terhubung. Mulai mengirim: " + file.getName()
                    + " (" + fileSize + " byte)");

            long startTime = System.nanoTime();

            // 1. Kirim metadata terlebih dahulu agar server tahu batas akhir pembacaan stream
            out.writeUTF(file.getName());
            out.writeLong(fileSize);
            out.writeUTF(fileHash);

            // 2. Kirim isi file per blok 4096 byte
            byte[] buffer = new byte[BUFFER_SIZE];
            int bytesRead;
            while ((bytesRead = fis.read(buffer)) != -1) {
                out.write(buffer, 0, bytesRead);
            }
            out.flush();

            long elapsedNanos = System.nanoTime() - startTime;
            double elapsedMs = elapsedNanos / 1_000_000.0;
            double throughputMbps = HashUtil.mbps(fileSize, elapsedNanos);

            System.out.println("==================================================");
            System.out.println("RINGKASAN PENGIRIMAN FILE (TCP)");
            System.out.println("==================================================");
            System.out.println("Tujuan         : " + serverIp + ":" + port);
            System.out.println("Nama File      : " + file.getName());
            System.out.println("Ukuran File    : " + fileSize + " byte");
            System.out.println("Hash SHA-256   : " + fileHash);
            System.out.printf(Locale.US, "Waktu Kirim    : %.2f ms%n", elapsedMs);
            System.out.printf(Locale.US, "Throughput     : %.2f Mbps%n", throughputMbps);
            System.out.println("==================================================");

        } catch (ConnectException e) {
            System.err.println("[ERROR] Koneksi ditolak oleh " + serverIp + ":" + port
                    + ". Pastikan TcpServer sudah berjalan dan Firewall TCP port " + port + " sudah dibuka.");
        } catch (UnknownHostException e) {
            System.err.println("[ERROR] Alamat IP/host tidak dikenal: " + serverIp);
        } catch (IOException e) {
            System.err.println("[ERROR] Gagal mengirim file via TCP: " + e.getMessage());
        }
    }
}
