package com.novagame.ai.shizuku;

interface IShellService {
    // Transaction id khusus yang dipakai Shizuku untuk menghentikan UserService.
    void destroy() = 16777114;

    // Menjalankan perintah shell (uid shell lewat Shizuku) dan mengembalikan output gabungan.
    String run(String command) = 1;
}
