import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketTimeoutException;
import java.util.Locale;
import java.util.Random;

/**
 * Server penerima file berbasis UDP DatagramSocket.
 * Mendukung simulasi packet loss opsional di sisi penerima.
 * Cara menjalankan: java UdpServer [port] [lossRate%]
 * Default: port = 5001, lossRate = 0
 */
public class UdpServer {

    private static final int DEFAULT_PORT = 5001;
    private static final int MAX_PACKET_SIZE = 2048; // Cukup untuk 4 byte seq + 1024 byte payload / metadata
    private static final int RECEIVE_TIMEOUT_MS = 5000; // Pengaman 5 detik jika paket END hilang
    private static final int SEQ_METADATA = 0;
    private static final int SEQ_END = -1;
    private static final String OUTPUT_DIR = "received";

    public static void main(String[] args) {
        int port = DEFAULT_PORT;
        double lossRate = 0.0;

        if (args.length >= 1) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException e) {
                System.err.println("[ERROR] Port harus berupa angka. Contoh: java UdpServer 5001 5");
                return;
            }
        }

        if (args.length >= 2) {
            try {
                lossRate = Double.parseDouble(args[1]);
                if (lossRate < 0.0 || lossRate > 100.0) {
                    System.err.println("[ERROR] lossRate harus antara 0 sampai 100 (%).");
                    return;
                }
            } catch (NumberFormatException e) {
                System.err.println("[ERROR] lossRate harus berupa angka (persen). Contoh: 5 atau 20");
                return;
            }
        }

        File outDir = new File(OUTPUT_DIR);
        if (!outDir.exists()) {
            outDir.mkdirs();
        }

        Random random = new Random();
        boolean isSimulation = lossRate > 0.0;

        // Bind DatagramSocket ke port UDP yang ditentukan
        try (DatagramSocket socket = new DatagramSocket(port)) {
            System.out.println("==================================================");
            System.out.println("[UDP SERVER] Aktif dan mendengarkan di port " + port);
            System.out.println("[UDP SERVER] File diterima akan disimpan di folder: " + OUTPUT_DIR + "/");
            if (isSimulation) {
                System.out.printf(Locale.US, "[UDP SERVER] MODE SIMULASI AKTIF: membuang %.1f%% paket data secara acak di sisi penerima.%n", lossRate);
            } else {
                System.out.println("[UDP SERVER] Mode normal (simulasi packet loss: 0%).");
            }
            System.out.println("[UDP SERVER] Tekan Ctrl+C untuk menghentikan server.");
            System.out.println("==================================================");

            byte[] receiveBuffer = new byte[MAX_PACKET_SIZE];

            // Loop utama untuk menangani sesi transfer secara berurutan
            while (true) {
                // Nonaktifkan timeout saat menunggu paket metadata transfer baru
                socket.setSoTimeout(0);
                System.out.println("\n[UDP SERVER] Menunggu paket metadata (seq=0)...");

                String safeFileName = null;
                long expectedSize = 0;
                int totalChunks = 0;
                String senderHash = "";
                String senderAddr = "";

                // 1. Tunggu paket metadata (seq = 0)
                while (true) {
                    DatagramPacket packet = new DatagramPacket(receiveBuffer, receiveBuffer.length);
                    socket.receive(packet);

                    if (packet.getLength() < 4) {
                        continue;
                    }

                    DataInputStream in = new DataInputStream(
                            new ByteArrayInputStream(packet.getData(), 0, packet.getLength()));
                    int seq = in.readInt();

                    if (seq == SEQ_METADATA) {
                        String rawFileName = in.readUTF();
                        expectedSize = in.readLong();
                        totalChunks = in.readInt();
                        senderHash = in.readUTF();
                        safeFileName = new File(rawFileName).getName();
                        senderAddr = packet.getAddress().getHostAddress() + ":" + packet.getPort();
                        break;
                    }
                    // Abaikan sisa paket data/END dari sesi sebelumnya jika ada
                }

                System.out.println("[UDP SERVER] Metadata diterima dari " + senderAddr
                        + " -> " + safeFileName + " (" + expectedSize + " byte, " + totalChunks + " paket data)");

                // Simpan potongan (chunk) berdasarkan nomor urut 1..totalChunks
                byte[][] chunks = new byte[totalChunks][];
                int receivedUnique = 0;
                int duplicateCount = 0;
                int simulatedDropped = 0;

                long firstDataTime = 0;
                long lastDataTime = 0;
                boolean endedByTimeout = false;

                // Aktifkan SO_TIMEOUT 5 detik sebagai pengaman jika paket END (-1) hilang
                socket.setSoTimeout(RECEIVE_TIMEOUT_MS);

                // 2. Terima paket data (seq >= 1) hingga paket END (seq = -1) atau timeout
                while (true) {
                    DatagramPacket packet = new DatagramPacket(receiveBuffer, receiveBuffer.length);
                    try {
                        socket.receive(packet);
                    } catch (SocketTimeoutException e) {
                        endedByTimeout = true;
                        System.out.println("[UDP SERVER] Timeout 5 detik tercapai (paket END tidak diterima). Menyelesaikan sesi...");
                        break;
                    }

                    if (packet.getLength() < 4) {
                        continue;
                    }

                    DataInputStream in = new DataInputStream(
                            new ByteArrayInputStream(packet.getData(), 0, packet.getLength()));
                    int seq = in.readInt();

                    if (seq == SEQ_END) {
                        break;
                    }

                    if (seq >= 1 && seq <= totalChunks) {
                        // Simulasi packet loss opsional di sisi penerima (hanya untuk paket data)
                        if (isSimulation && (random.nextDouble() * 100.0) < lossRate) {
                            simulatedDropped++;
                            continue;
                        }

                        // Timer dihitung dari paket data pertama sampai paket data terakhir (BUKAN sampai timeout)
                        long now = System.nanoTime();
                        if (firstDataTime == 0) {
                            firstDataTime = now;
                        }
                        lastDataTime = now;

                        int index = seq - 1;
                        if (chunks[index] == null) {
                            int payloadLen = packet.getLength() - 4;
                            byte[] payload = new byte[payloadLen];
                            System.arraycopy(packet.getData(), 4, payload, 0, payloadLen);
                            chunks[index] = payload;
                            receivedUnique++;
                        } else {
                            // Abaikan paket duplikat
                            duplicateCount++;
                        }
                    }
                }

                // 3. Susun ulang file dari chunk yang diterima sesuai urutan nomor urut
                File outputFile = new File(outDir, "udp_" + safeFileName);
                long receivedBytes = 0;
                try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                    for (int i = 0; i < totalChunks; i++) {
                        if (chunks[i] != null) {
                            fos.write(chunks[i]);
                            receivedBytes += chunks[i].length;
                        }
                    }
                    fos.flush();
                }

                // 4. Hitung metrik performa, packet loss, dan verifikasi SHA-256
                long elapsedNanos = (firstDataTime > 0 && lastDataTime >= firstDataTime)
                        ? (lastDataTime - firstDataTime) : 0;
                double elapsedMs = elapsedNanos / 1_000_000.0;
                double throughputMbps = HashUtil.mbps(receivedBytes, elapsedNanos);
                double actualLossPercent = (totalChunks > 0)
                        ? ((totalChunks - receivedUnique) * 100.0) / totalChunks
                        : 0.0;

                String receiverHash = HashUtil.sha256(outputFile);
                boolean isMatch = (receivedBytes == expectedSize)
                        && (receivedUnique == totalChunks)
                        && senderHash.equalsIgnoreCase(receiverHash);
                String status = isMatch ? "COCOK" : "TIDAK COCOK";

                String protocolCsv = isSimulation
                        ? String.format(Locale.US, "UDP_SIMULASI_%.0f%%", lossRate)
                        : "UDP";
                String protocolText = isSimulation
                        ? String.format(Locale.US, "UDP [SIMULASI LOSS %.1f%% di sisi penerima]", lossRate)
                        : "UDP";

                // 5. Cetak laporan hasil dan baris CSV
                System.out.println("==================================================");
                System.out.println("HASIL PENERIMAAN FILE (" + (isSimulation ? "UDP - SIMULASI" : "UDP") + ")");
                System.out.println("==================================================");
                System.out.println("Protokol       : " + protocolText);
                System.out.println("Nama File      : " + safeFileName);
                System.out.println("Ukuran File    : " + expectedSize + " byte (diterima: " + receivedBytes + " byte)");
                System.out.printf(Locale.US, "Waktu Transfer : %.2f ms%s%n", elapsedMs,
                        endedByTimeout ? " (diukur sampai paket data terakhir, tidak termasuk timeout)" : "");
                System.out.printf(Locale.US, "Throughput     : %.2f Mbps%n", throughputMbps);
                System.out.println("Paket          : " + totalChunks + " dikirim / " + receivedUnique
                        + " diterima (duplikat diabaikan: " + duplicateCount + ")");
                if (isSimulation) {
                    System.out.printf(Locale.US, "Packet Loss    : %.2f%% [SIMULASI: %d paket dibuang penerima]%n",
                            actualLossPercent, simulatedDropped);
                } else {
                    System.out.printf(Locale.US, "Packet Loss    : %.2f%%%n", actualLossPercent);
                }
                System.out.println("Hash Pengirim  : " + senderHash);
                System.out.println("Hash Penerima  : " + receiverHash);
                System.out.println("Status Hash    : " + status);
                System.out.println("Disimpan ke    : " + outputFile.getPath());
                System.out.printf(Locale.US, "CSV: %s,%s,%d,%.2f,%.2f,%d,%d,%.2f,%s%n",
                        protocolCsv, safeFileName, receivedBytes, elapsedMs, throughputMbps,
                        totalChunks, receivedUnique, actualLossPercent, status);
                System.out.println("==================================================");
            }
        } catch (IOException e) {
            System.err.println("[ERROR] Gagal menjalankan UdpServer di port " + port + ": " + e.getMessage());
        }
    }
}
