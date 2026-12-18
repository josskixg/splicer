# Splicer — Brand & Visual Identity Guidelines

## 1. Core Idea
**Splicer** adalah platform instrumentasi dinamis, binary splicing, dan reverse-engineering Android modern berbasis **Kotlin + Jetpack Compose + C++20 NDK**.

Identitas visual utamanya (**"Sheared S + Center Splicer Slash"**) terdiri dari tiga elemen geometris simetris titik (`180°` point-symmetry): lengan eksekusi atas (`#00E5FF` / `#0097A7`), bilah potong miring **`45°` (`/`)** tepat di tengah `(128, 128)` (`#F0F6FC` pada tema gelap, `#0B0E14` pada tema terang), dan lengan bawah hasil *splice* (`#FFB020` / `#E65100`) dengan kanal ruang negatif `14.14u` yang jelas di kedua sisi bilah.

## 2. Geometry & Construction Rules
- **Canvas Master**: `256 × 256` unit (`1:1`), tanpa elemen `<text>`, tanpa filter raster, tanpa stroke mengambang (seluruh bentuk adalah 3 closed `<path>`).
- **Sudut Konstruksi**: murni `0°`, `45°`, dan `90°` — selaras dengan chamfer pada custom wordmark `SPLICER`.
- **Ketebalan Lengan & Bilah Tengah**: `34u` pada lengan master dan bilah slash pusat `x + y = 244..268` (`16.97u` lebar diagonal), diperkuat untuk ukuran mikro `16 × 16 px` pada `splicer-symbol-small.svg`.
- **Clear Space**: minimal `1×` ketebalan lengan (`34u` atau ~13% lebar simbol) di sekeliling mark.
- **Ukuran Minimum**:
  - Master Symbol: `24 px`
  - Small-Size Cut (`splicer-symbol-small.svg`): `16 px`
  - Horizontal Lockup: tinggi minimal `28 px`

## 3. Color Palette

| Token | Nama | HEX | RGB | Peran |
| :--- | :--- | :--- | :--- | :--- |
| `Obsidian` | Deep Chassis | `#0B0E14` | `11, 14, 20` | Background utama aplikasi, adaptive icon tile, surface gelap |
| `SlateCore` | Elevated Surface | `#131924` | `19, 25, 36` | Card surface, code editor gutter, panel sekunder |
| `SpliceCyan` | Primary Upper Arm | `#00E5FF` | `0, 229, 255` | Aksen primer, lengan atas simbol, indikator hook aktif |
| `LaserAmber` | Spliced Lower Arm | `#FFB020` | `255, 176, 32` | Aksen sekunder, lengan bawah hasil trampoline, indikator kernel/patch |
| `PureSignal` | Foreground Text | `#F0F6FC` | `240, 246, 252` | Wordmark pada tema gelap & teks utama |

## 4. Asset Inventory (`brand/`)
- `splicer-symbol-color.svg` — Master simbol duo-tone (`#00E5FF` + `#FFB020`) transparan.
- `splicer-app-icon.svg` — Master ikon aplikasi di atas tile `Obsidian #0B0E14`.
- `splicer-symbol-black.svg` — Master monokrom hitam (`100/100` SVG audit).
- `splicer-symbol-small.svg` — Versi khusus ukuran kecil (`16–24 px` / favicon).
- `splicer-lockup-dark.svg` & `splicer-lockup-light.svg` — Horizontal lockup (simbol + custom vector wordmark `SPLICER`).
- `splicer-wordmark.svg` — Custom geometric vector wordmark mandiri.
- `concepts/` — Arsip ketiga eksplorasi konsep (`A: Sheared S`, `B: Detour Rail`, `C: Dual Blades`) beserta `concept-sheet.png`.
- `exports/` — Varian otomatis satu warna (hitam, putih, `#00E5FF` mono), `favicon.ico`, `site.webmanifest`, serta ekspor PNG multi-ukuran.
- `renders/` — Pratinjau PNG resolusi tinggi (`splicer-app-icon.png`, `splicer-lockup-dark.png`, `splicer-social-preview.png` `1280×640`).
