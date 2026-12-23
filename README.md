# FGOa — Story Pilot (v1.0.0)

App Android siêu nhẹ giúp **tự động cày Story Fate/Grand Order NA** — thiết kế tối giản **"bật là tự chơi"**, không cần cắt ảnh mẫu hay cấu hình phức tạp như FGA.

## Tính năng nổi bật (v1.0.0)
- **Zero-setup:** Không cần Root, không cần Shizuku, không cần popup chụp màn hình mỗi lần mở (dùng `AccessibilityService.takeScreenshot()` của Android 11+).
- **Offline OCR (Google ML Kit):** Tự đọc chữ tiếng Anh ngay trên điện thoại (không cần mạng, không cần tải dữ liệu ngoài).
- **Tự nhận diện vùng game 16:9:** Hoạt động mượt trên màn hình dài 20:9 (tối ưu cho **Redmi Note 14 Pro+ / HyperOS**).
- **Tự cày Story:**
  - Tự bấm `SKIP` → `YES`.
  - Tự chọn nhánh hội thoại (ưu tiên ô trên).
  - Tự tìm node `MAIN QUEST` / `NEXT` / `NEW` trên bản đồ.
  - Tự chọn **NPC / Story Support** (nếu không có thì lấy Support đầu).
  - Tự bấm `Start Quest` & `ATTACK`.
  - **AI chọn thẻ thông minh:** Ưu tiên xả **NP** → **Effective/Weak** → **Mighty Chain (B-A-Q)**, né thẻ **Resist**.
  - Tự bấm Skill Servant an toàn mỗi lượt (có thể tắt/bật).
  - Tự qua màn kết quả (`NEXT` / `CLOSE` / `OK`) & bỏ qua lời mời kết bạn.
- **Khóa an toàn tuyệt đối (SQ Guard):**
  - Chặn hoàn toàn việc tự dùng **Saint Quartz** để hồi AP hoặc hồi sinh.
  - Tự dừng và cảnh báo khi thua trận hoặc hết AP (tùy chọn bật ăn Táo Bạc/Đồng).

## Cách cài trên Redmi Note 14 Pro+ (HyperOS)
1. Vào mục **Releases** bên phải (hoặc trên điện thoại cuộn xuống mục Releases) → tải **`FGOa-v1.0.0.apk`** về cài đặt.
2. Mở **FGOa**, cấp 2 quyền: **Trợ năng (Accessibility)** và **Hiển thị trên ứng dụng khác**.
   - Nếu nút Trợ năng bị mờ: `Cài đặt → Ứng dụng → FGOa → dấu 3 chấm góc phải → Cho phép cài đặt bị hạn chế`.
   - Chống tắt app khi treo ngủ: `Thông tin ứng dụng FGOa → Tiết kiệm pin → Không hạn chế`.
3. Nhấn **`BẬT FGOa & MỞ FGO NA`** → vào game bấm nút **Play** trên thanh nổi!
