# TCP vs UDP File Transfer (Java Socket Programming)

Project Akhir Semester mata kuliah **Jaringan Komputer** — Program Studi Informatika, UPN "Veteran" Jakarta.

Aplikasi konsol client-server berbasis **Java Socket (`java.net`)** tanpa library eksternal untuk membandingkan karakteristik protokol **TCP** dan **UDP** pada jaringan LAN kabel Ethernet (keberhasilan pengiriman, integritas data via SHA-256, waktu transfer, throughput, dan packet loss).

## Struktur File

- `HashUtil.java` — Menghitung SHA-256 file dan throughput (Mbps).
- `TcpServer.java` — Server penerima file menggunakan `ServerSocket` (default port `5000`).
- `TcpClient.java` — Client pengirim file menggunakan `Socket`.
- `UdpServer.java` — Server penerima file menggunakan `DatagramSocket` (default port `5001`), mendukung simulasi packet loss opsional.
- `UdpClient.java` — Client pengirim file via UDP tanpa ACK dan tanpa retransmisi.

## Konfigurasi Jaringan LAN

| Perangkat | IP Address | Subnet Mask | Port |
|---|---|---|---|
| Laptop Server | `192.168.1.10` | `255.255.255.0` | TCP `5000`, UDP `5001` |
| Laptop Client | `192.168.1.11` | `255.255.255.0` | Ephemeral |

## Prasyarat

- JDK 17 atau lebih baru (`javac` dan `java` tersedia di `PATH`).
- Dua laptop Windows terhubung kabel LAN Ethernet.
- Windows Firewall di laptop Server mengizinkan inbound TCP `5000`, UDP `5001`, dan ICMPv4.

## Kompilasi

```powershell
javac *.java
```

## Membuat File Uji (PowerShell di Laptop Client)

```powershell
# 1 MB, 10 MB, 50 MB berisi byte acak
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
foreach ($mb in 1, 10, 50) {
    $bytes = New-Object byte[] ($mb * 1MB)
    $rng.GetBytes($bytes)
    [System.IO.File]::WriteAllBytes("test${mb}mb.bin", $bytes)
}
```

## Cara Menjalankan

> Jalankan **Server terlebih dahulu** di Laptop Server (`192.168.1.10`), lalu jalankan **Client** di Laptop Client (`192.168.1.11`).

### 1. Transfer TCP
- **Laptop Server:**
  ```powershell
  java TcpServer 5000
  ```
- **Laptop Client:**
  ```powershell
  java TcpClient 192.168.1.10 5000 test10mb.bin
  ```

### 2. Transfer UDP (Normal)
- **Laptop Server:**
  ```powershell
  java UdpServer 5001 0
  ```
- **Laptop Client:**
  ```powershell
  java UdpClient 192.168.1.10 5001 test10mb.bin 0
  ```

### 3. Transfer UDP (Simulasi Loss di Sisi Penerima)
- **Laptop Server (contoh simulasi 5%):**
  ```powershell
  java UdpServer 5001 5
  ```
- **Laptop Client:**
  ```powershell
  java UdpClient 192.168.1.10 5001 test10mb.bin 0
  ```

### 4. Transfer UDP dengan Delay antar Paket (1 ms)
- **Laptop Server:**
  ```powershell
  java UdpServer 5001 0
  ```
- **Laptop Client:**
  ```powershell
  java UdpClient 192.168.1.10 5001 test10mb.bin 1
  ```

## Output

File hasil transfer disimpan otomatis di folder `received/` dengan prefix `tcp_` atau `udp_`. Server menampilkan ringkasan metrik dan satu baris format CSV untuk memudahkan rekap hasil pengujian:

```text
CSV: protokol,file,ukuran,ms,mbps,total_paket,paket_diterima,loss%,status
```

## Referensi

Davis, K., Turner, J. W., & Yocom, N. (2004). *The Definitive Guide to Linux Network Programming*. Apress. Chapter 3: Socket Programming.
