# Macro Monile 1.0.1

Trước đây tên CUTTOOL Mobile (1.0.0); đổi tên thành Macro Monile từ 1.0.1. Package vẫn `vn.wafu.mobile` để cài đè giữ dữ liệu.

Macro cảm ứng Genshin Impact cho Android, chạy bằng **Shizuku**, không root,
không Accessibility Service, không quyền Internet.

Thiết bị đích: Realme RMX5010 (Snapdragon 8 Elite), Android 17 / ColorOS 17,
1080×2376, 120 Hz, Shizuku + Wireless Debugging.

> `applicationId` cố ý giữ `vn.wafu.mobile` và cùng khóa ký debug với Wafu
> Mobile 0.1.x: cài đè bản này **không mất** hiệu chỉnh điểm chạm, macro,
> WAIT, cặp A/B và vị trí nút nổi. Đổi applicationId sẽ mất toàn bộ dữ liệu.

## Cơ chế điều khiển (đã kiểm chứng trên máy thật ở bản 0.1.0)

Shizuku bind một UserService (`input/TouchService`) chạy bằng uid shell
(2000). Service đó gọi `InputManagerGlobal.injectInputEvent` bơm
MotionEvent đa điểm (DOWN/MOVE/UP, tối đa 10 pointer, ID ổn định) vào uid
của game. Shizuku **không** tự có quyền inject trong mọi trường hợp: cần
Shizuku đang chạy, app được cấp quyền Shizuku, và game đích chấp nhận sự
kiện từ shell. Nếu Android từ chối, app báo lỗi và hủy gesture an toàn
(ACTION_CANCEL), không giả vờ thành công.

Không dùng Accessibility để inject. Không root.

## Kiến trúc

```
app/src/main/java/vn/wafu/mobile/
├── MobileApp.kt            wiring: ShizukuManager + MacroEngine
├── input/                  InputEngine, TouchService (UserService), TouchState, ITouch
├── timing/                 TimingEngine (monotonic deadline), TimingStats
├── macro/                  MacroEngine (1 macro/lần), Skirk, Mavuika
├── shizuku/                ShizukuManager (quyền, bind, mất kết nối)
├── floating/               FloatingController (nút nổi, foreground service)
├── combo/                  ComboManager (cặp A/B độc lập)
├── recorder/               MacroRecorder (ghi RAW + WAIT)
├── backup/                 BackupManager (1 macro), FullBackup (toàn bộ)
├── data/                   Profile (lưu trữ, JSON version 7, đọc được v1–v6)
└── ui/                     Main (màn hình chính), Field (hiệu chỉnh/sân thử/ghi/benchmark)
```

- **TimingEngine**: monotonic clock (`elapsedRealtimeNanos`), chờ theo
  deadline tuyệt đối nên sai số không cộng dồn; hủy được ngay.
- **MacroEngine**: một thread timing duy nhất; đang chạy thì từ chối chạy
  chồng; dừng luôn giải phóng mọi pointer đang giữ.
- **Dữ liệu** nằm trong SharedPreferences + file backup ngoài APK; cập nhật
  APK (cùng applicationId + chữ ký) không xóa dữ liệu.

## Tính năng

### Kết nối (trên cùng màn hình chính)
Hai nút cạnh nhau: **Kết nối Shizuku** và **Wireless Debugging** (mở cài
đặt gỡ lỗi không dây để khởi động Shizuku). Trạng thái hiển thị ngay trên
hai nút. Mất Shizuku: macro đang chạy bị dừng, cấu hình giữ nguyên, app
hướng dẫn kết nối lại.

### Skirk A/B + nút nổi
- **A mặc định**: Skirk EQA 120fps (có Q). **B mặc định**: Skirk EA 120fps
  (không Q). Hai combo độc lập, cấu hình/WAIT riêng.
- Nút nổi: ▶/■ chạy/dừng (mặc định lặp tới khi bấm ■), **A⇄/B⇄** đổi combo
  ngay trong game, ☰ mở menu combo. Đang chạy mà đổi A/B: macro cũ dừng
  trước, không bao giờ hai combo chạy đồng thời.
- Kéo ☰ để di chuyển, vị trí được ghi nhớ. Ẩn khi màn hình dọc / khi quay
  màn hình (tùy chọn trong Timing).
- Đổi cặp A/B trong app: "Đổi nhanh A/B".

### Mavuika
CDCDCF (timing ms tuyệt đối từ Wafu), **Overload** và **Melt** là mẫu từ
nhịp CDCDCF với WAIT khác nhau — timing phản ứng **chưa kiểm chứng trên
máy**, sao chép combo rồi chỉnh WAIT theo đội hình. Arlecchino Overload
N2W giữ lại. E/Q mở đầu chỉnh được thời gian giữ/chờ.

### Chỉnh WAIT / quản lý macro
Tạo mới, sửa, nhân bản, đổi tên, xóa, sao chép-rồi-chỉnh-WAIT. Chạm một
bước để đổi khối hoặc sửa WAIT; nhấn giữ để chèn/xóa bước. Preset không
sửa trực tiếp: sửa preset sẽ tạo bản sao của riêng bạn (không hardcode
combo vào code theo kiểu không sửa được — mọi combo đều sao chép/chỉnh
được và lưu lâu dài).

### Ghi macro
"Kiểm tra và chạy → Ghi macro cảm ứng": nút nổi tự ẩn, màn hình ngang ghi
đa điểm (tọa độ chuẩn hóa 0–1, thời gian giữa thao tác thành WAIT, MOVE
được lọc thưa). Thanh trên cùng: **■ Lưu** (trái) / **Hủy** (phải), vùng
này không bị ghi. Lưu thành macro, phát lại bằng nút nổi, sửa WAIT/xóa
bước trong trình sửa. Macro ghi tay chỉ gồm bước RAW + WAIT.

### Benchmark timing
"Kiểm tra và chạy → Benchmark timing (30 chạm)": bơm 30 chạm theo deadline
vào chính app, báo thành công/bỏ lỡ, P50/P95/P99, lệch lớn nhất (ms và
px). Không tuyên bố chính xác tuyệt đối: số đo phụ thuộc máy và tải game.

## Build bằng AndroidIDE (trên điện thoại)

1. Giải nén ZIP project, mở thư mục gốc bằng AndroidIDE.
2. AndroidIDE tự tải Gradle 8.13 (wrapper), AGP 8.13.0, Kotlin 2.0.21.
   Cần Android SDK 37 (compileSdk 37, targetSdk 34, minSdk 34), JDK 17. targetSdk giữ 34 như bản đã chạy trên máy; chỉ nâng sau khi test thật trên Android 17.
3. Chạy task `assembleDebug` (hoặc nút Run). APK ở
   `app/build/outputs/apk/debug/app-debug.apk`.
4. Nếu AndroidIDE báo AGP chưa hỗ trợ compileSdk 37: `gradle.properties`
   đã có `android.suppressUnsupportedCompileSdk=37`; nếu vẫn lỗi, hạ
   `compileSdk` xuống mức SDK đã cài (34+) — code không dùng
   API riêng của SDK 37.
5. Để cài đè giữ dữ liệu Wafu Mobile cũ, APK phải cùng chữ ký debug với
   bản đã cài. ZIP kèm `manual-build/debug.keystore` (khóa debug dùng cho
   APK bàn giao); cấu hình signingConfig debug trỏ vào file đó nếu muốn
   build trên điện thoại mà vẫn cài đè được.

Build ngoài AndroidIDE (máy tính/VM): `./manual-build.sh test` — build tay
bằng aapt2/kotlinc/d8 (không Gradle), chạy unit test, ký debug, xuất
`macro-monile-1.0.1-debug.apk`.

## Hướng dẫn sử dụng nhanh

1. Bật **Wireless Debugging** (nút trong app), mở Shizuku → khởi động qua
   gỡ lỗi không dây.
2. Trong Macro Monile chạm **Kết nối Shizuku**, cấp quyền.
3. Hiệu chỉnh 6 điểm chạm (A/D/E/Q/tâm cần/điểm đẩy W) từ ảnh chụp ngang
   hoặc nền trống. Xoay ngang đúng kích thước game.
4. Chạm **Bật macro (nút nổi)**, cấp quyền hiển thị trên app khác nếu hỏi.
5. Vào game: ▶ chạy combo đang chọn (lặp), ■ dừng, A⇄/B⇄ đổi Skirk
   có Q/không Q, ☰ đổi nhân vật/combo. Kéo nút nổi tránh 6 điểm chạm.

## Backup / khôi phục

- **Xuất backup đầy đủ**: macro + WAIT + tọa độ + cặp A/B + vị trí nút nổi
  vào 1 file JSON (mục Cấu hình). Khôi phục đọc cả file backup đầy đủ lẫn
  JSON cấu hình cũ; trước khi ghi đè, app tự snapshot dữ liệu hiện tại vào
  bộ nhớ trong (`files/backups/pre-import-*.json`).
- **Xuất/khôi phục 1 macro**: mục Quản lý macro.
- Nên xuất backup đầy đủ trước mỗi lần nâng cấp lớn.

## Giới hạn đã biết

- Bản 1.0.0 chưa chạy thử trên RMX5010; cơ chế inject giữ nguyên bản
  0.1.0 đã chạy được, nhưng giao diện/ghi macro/benchmark cần test thật.
- Mavuika Overload/Melt là mẫu chỉnh WAIT, chưa kiểm chứng timing.
- Inject phụ thuộc Shizuku + game chấp nhận sự kiện shell; bản game khác
  nhau có thể khác nhau. Chọn đúng bản game trong Cấu hình.
- Macro có thể vi phạm điều khoản của game; tự cân nhắc rủi ro tài khoản.

## Giấy phép

MIT (xem LICENSE). Cơ chế Shizuku UserService học từ CUTTOOL Mobile
(MIT, xem assets/CUTTOOL-LICENSE.txt); combo/timing Skirk-Mavuika từ Wafu.
