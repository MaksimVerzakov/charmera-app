# Kodak Charmera — Hardware & File Format Reference

All USB descriptors, directory layouts, JPEG EXIF defects, and AVI stream structures below were **verified read-only against a physical Kodak Charmera** (1987 Blind Box edition).

---

## 1. Camera Overview

- **Product:** KODAK CHARMERA Keychain Digital Camera (licensed to RETO Production Ltd., 1987 Kodak Fling homage).
- **Chipset:** Generalplus 32-bit `GPCV` ARM7 SoC.
- **Sensor & Lens:** 1/4" CMOS, 1.6MP (`1440 × 1080`), 35mm equivalent `f/2.4` fixed-focus lens, optical viewfinder + rear LCD, automatic LED flash.
- **Physical & Power:** `58 × 24.5 × 20 mm`, `30 g`, ABS shell, rechargeable `200 mAh` LiPo, USB-C charging & data transfer.
- **Storage:** microSD card (`1 GB – 128 GB`). The camera's own Format option made our 32 GB card **MS-DOS FAT32** (MBR, 32 KB clusters, label `NO NAME`). Other owners report cards formatted as **exFAT** (MBR partition type `0x07`): [rfoel/charmera](https://github.com/rfoel/charmera), [sparkyfen/charmera](https://github.com/sparkyfen/charmera). The app reads and cleans up both. exFAT has been tested with card images, not yet with a card from the camera.
- **Creative Modes:** 4 built-in photo frames (Painter, Negative film, Kodak, 1987), 7 color/pixel filters, optional burned-in date stamp.

---

## 2. USB Mass Storage Descriptors (Hardware-Verified)

| Field | Value | Notes |
| :--- | :--- | :--- |
| Vendor ID (`idVendor`) | `0x1b3f` (`6975`) | Generalplus Technology Inc. |
| Product ID (`idProduct`) | `0x8301` (`33537`) | Charmera Mass Storage mode |
| Device Release (`bcdDevice`) | `0x0100` | |
| USB Interface Class | `0x08` | Mass Storage Class (Bulk-Only Transport) |
| Product / Serial String | `eEGENARPLUL-SSMC` | UTF-16 byte-swapped `"GENERALPLUS-MSDC"` |
| Link Speed / Power | USB 2.0 High Speed (`480 Mb/s`), `100 mA` | |

**Detection:** the app accepts a USB device only if both IDs match (`CharmeraUsb.kt` and `res/xml/usb_device_filter.xml`). USB sticks, card readers and other cameras are ignored.

- The IDs belong to the chip maker, not to Kodak. Another camera with the same Generalplus chip could report the same pair, and nothing in the USB descriptors would tell it apart.
- They were read from one 1987 edition camera. Check the Millennium edition before the first public release.

---

## 3. Card Directory Layout & Naming

Charmera stores **both photos and videos in `/DCIM/`** using a single shared 4-digit sequential counter:
- Photos: `/DCIM/PICT0000.jpg`, `/DCIM/PICT0001.jpg`, … (lowercase `.jpg`)
- Videos: `/DCIM/MOVI0004.avi`, … (lowercase `.avi`)

When scanning a mounted volume:
- Prioritize `/DCIM/` and recursively scan additional standard camera directories (`/PHOTO/`, `/VIDEO/`, `/SPIDCIM/`) case-insensitively for `.jpg`, `.jpeg`, `.avi`.
- Always ignore system/hidden folders: `System Volume Information`, `LOST.DIR`, `.fseventsd`, `.Spotlight-V100`, `.Trashes`, and dot-prefixed files (`._*`).

---

## 4. JPEG Photo Format & Verified Firmware Defects

Inspected from real Charmera files (`DCIM/PICT0000.jpg` – `PICT0003.jpg`):

| # | Defect | Observed Real Bytes | Required Fix (Lossless) |
| :--- | :--- | :--- | :--- |
| 1 | **Extra-colon EXIF dates** | `DateTime (0x0132)`, `DateTimeOriginal (0x9003)`, `DateTimeDigitized (0x9004)` = `"2026:12:21:19:12:35"` | Normalize `YYYY:MM:DD:HH:MM:SS` → `YYYY:MM:DD HH:MM:SS` |
| 2 | **Misplaced `APP1` marker** | `APP1 (0xFFE1)` appears at offset `616` *after* `SOF0`, `COM`, `DQT`, `DRI`, `DHT` | Emit rebuilt clean `APP1` immediately after `SOI (0xFFD8)` and remove original malformed `APP1` |
| 3 | **Out-of-bounds TIFF pointers** | `MakerNote (0x927C)` `off=784, len=1164` and `InteropIFD (0xA005)` `off=1948` inside a `784`-byte TIFF payload | Strip `0x927C` and `0xA005` during APP1 rebuild |
| 4 | **Wrong EXIF dimensions** | `ExifImageWidth (0xA002) = 640`, `ExifImageHeight (0xA003) = 480` while `SOF0` is `1440 × 1080` | Write true `SOF0` width/height (`1440 × 1080`) |
| 5 | **Generic chipset Make/Model** | `Make = "Generalplus"`, `Model = "CBB3"` | Write `Make = "KODAK"`, `Model = "CHARMERA"` while **preserving valid exposure tags** (`ExposureTime`, `FNumber`, `ISO`, `FocalLength`, `Orientation`) |

**Lossless Guarantee:** All JPEG scan markers (`SOF0`, `DQT`, `DRI`, `DHT`, `SOS` compressed entropy data through `EOI`) are copied **byte-for-byte** without decoding or re-encoding pixel data.

---

## 5. AVI Video Format & Verified Firmware Quirks

Inspected from real Charmera video (`DCIM/MOVI0004.avi`):

- **Muxer Signature:** `GP$322 Generalplus AviPackerV3 20140916` (inside `hdrl` `JUNK` chunk).
- **Container Structure:** Standard AVI 1.0:
  `RIFF('AVI ')` → `LIST('hdrl')` → `LIST('movi')` → `CHUNK('idx1')` → `LIST('INFO')` → `CHUNK('JUNK')`.
- **Video Stream (`00dc`):**
  - FourCC: `mjpg` / `MJPG`, **`1440 × 1080`**, **`30.000 fps`** (`scale = 1, rate = 30`, `usPerFrame = 33333`).
  - Each `00dc` chunk is a standalone baseline JPEG starting `FFD8FFC0`, **including all 4 `DHT` Huffman tables**, ending with `FFD9` followed by ~16 trailing alignment bytes.
  - Interleaved inside `movi` with padding `JUNK` chunks.
- **Audio Stream (`01wb`):**
  - Uncompressed **PCM (`wFormatTag = 0x0001`)**, **Mono (`1` channel)**, **`16,000 Hz`**, **16-bit signed little-endian** (`32,000 bytes/sec`, `blockAlign = 2`).
  - Stored in exact `32,000`-byte (`1.000 s`) chunks.
- **CRITICAL — `idx1` Repeated-Offset Frame-Hold Timing:**
  - In real lighting, the 1/4" sensor captures fewer physical frames per second (~13–15 fps; e.g., `83` unique `00dc` chunks inside `movi` for a `6.23 s` clip).
  - `AviPackerV3` pads the stream to `30.000 fps` (`187` logical frames matching `6.00 s` of audio) by **repeating the same `movi` chunk offset multiple times in `idx1`**.
  - **Engineering rule:** Both the in-app player (M5) and MP4 transcoder (M6) MUST read the frame timeline from `idx1` (not raw sequential `movi` scan), reusing the previously decoded frame whenever consecutive `idx1` entries reference the same `movi` byte offset. This guarantees **exact A/V sync** and ~2× faster transcoding.
- **Hardcoded `2010-06-29` Container Date:**
  - `LIST('INFO')` at the end of the file contains `ICRD = "2010-06-29"`.
  - **Engineering rule:** Ignore `ICRD` completely; resolve video capture time from FAT32 `mtime` (with optional user batch date-offset override in M8 if the camera clock was unset).
