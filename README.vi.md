<div align="center">

# StudyOnTV · Máy tính bảng / Điện thoại / Android TV

### Học trước, xem sau · Thấy rõ từng bước tiến bộ của bé

**Learn first. Watch later.** · Ứng dụng **kiểm soát thời gian xem TV cho trẻ** và **quản lý màn hình Android TV / Google TV / máy tính bảng** hoàn toàn cục bộ, không cần tự dựng máy chủ.

[![Stars](https://img.shields.io/github/stars/chadyi/StudyOnTV?style=for-the-badge&logo=github&label=Stars)](https://github.com/chadyi/StudyOnTV/stargazers)
[![Release](https://img.shields.io/github/v/release/chadyi/StudyOnTV?style=for-the-badge&label=Release)](https://github.com/chadyi/StudyOnTV/releases/latest)
[![Website](https://img.shields.io/badge/Trang%20ch%E1%BB%A7-Tr%E1%BA%A3i%20nghi%E1%BB%87m-d8f45c?style=for-the-badge)](https://chadyi.github.io/StudyOnTV/en/)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/chadyi/StudyOnTV)
[![License](https://img.shields.io/badge/license-Personal%20Use%20Only-orange?style=for-the-badge)](./LICENSE)

[![Trendshift: #1 Kotlin Repository of the Day](https://trendshift.io/api/badge/trendshift/repositories/338664/daily?language=Kotlin)](https://trendshift.io/repositories/338664)
[![Trendshift: #9 Kotlin Repository of the Week](https://trendshift.io/api/badge/trendshift/repositories/338664/weekly?language=Kotlin)](https://trendshift.io/repositories/338664)

</div>

---

[简体中文](./README.md) · [繁體中文](./README.zh-TW.md) · [English](./README.en.md) · **Tiếng Việt** · [日本語](./README.ja.md) · [한국어](./README.ko.md) · [Español](./README.es.md) · [Français](./README.fr.md) · [Deutsch](./README.de.md) · [Русский](./README.ru.md) · [ไทย](./README.th.md) · [Bahasa Indonesia](./README.id.md)

---

## Tải xuống & Cài đặt

Cài đúng phiên bản APK cho từng thiết bị trong gia đình (dùng chung định dạng ngân hàng đề và quy tắc học tập):

- [**Tải trực tiếp từ GitHub Releases (chính thức, đầy đủ các bản APK)**](https://github.com/chadyi/StudyOnTV/releases/latest)
  - **Bản TV (`tv`)**: Dành cho Android TV, Google TV, TV Box, máy chiếu thông minh.
  - **Bản Điện thoại / Máy tính bảng (`mobile`)**: Dành cho điện thoại và máy tính bảng Android của bé.
  - **Ứng dụng Phụ huynh (`parent`)**: Cài trên điện thoại Android của phụ huynh để tự động dò thiết bị trong mạng LAN, cài đặt không dây và cấp quyền ADB cho TV mà không cần USB hay máy tính.
  - **Phiên bản riêng tư Local-Only (`-PlocalOnly=true`)**: Bản dựng không kết nối internet ngoài, phù hợp cho gia đình ưu tiên quyền riêng tư tuyệt đối (tắt kiểm tra cập nhật trực tuyến và gửi báo cáo ra ngoài).

**Cách cài đặt nhanh**:
- **Điện thoại / Máy tính bảng của bé**: Tải và cài trực tiếp APK bản `mobile`.
- **Android TV / Google TV**: Bật *Tùy chọn nhà phát triển* và *Gỡ lỗi qua mạng (ADB)* trên TV, sau đó dùng ứng dụng **StudyOnTV Phụ huynh** trên điện thoại Android cùng Wi-Fi để cài đặt không dây và cấp quyền một chạm (hoặc cài qua USB / máy tính bằng `adb install`).
- **Phụ huynh dùng iPhone hoặc máy tính**: Không cần cài thêm ứng dụng; chỉ cần quét mã QR hoặc mở địa chỉ mạng LAN hiển thị trên TV bằng trình duyệt.

Mở lần đầu để đặt mật khẩu quản trị và cấp quyền theo nhu cầu (cũng có thể dùng chế độ **Chỉ học, không khóa màn hình** trước). Khi nâng cấp phiên bản mới, cài đè trực tiếp, không gỡ bản cũ để giữ nguyên dữ liệu.

👉 **[Xem hướng dẫn cài đặt chi tiết & bật gỡ lỗi trên từng hãng TV → docs/install.md](./docs/install.md)**

---

## Tính năng nổi bật

StudyOnTV giúp trẻ **học bài trước khi xem TV**: hoàn thành nhiệm vụ học tập để mở khóa thời gian giải trí, hết giờ lại hiện bài học tiếp theo. Máy tính bảng và điện thoại hỗ trợ cảm ứng, công thức toán, nhập giọng nói và viết tay; TV tối ưu hoàn toàn cho điều khiển từ xa. Toàn bộ ngân hàng câu hỏi, quy tắc và lịch sử học tập được lưu cục bộ ngay trên thiết bị.

- **Luyện đề ngoại tuyến đa dạng câu hỏi**: Hỗ trợ trắc nghiệm một đáp án, nhiều đáp án, đúng/sai, điền khuyết và tự luận; hiển thị công thức toán **LaTeX ngoại tuyến** sắc nét (KaTeX đóng gói sẵn).
- **Flashcard lặp lại ngắt quãng (Spaced Repetition)**: Chế độ *Học trước làm sau* ưu tiên ôn tập các câu đến hạn theo đường cong ghi nhớ, tự điều chỉnh lịch ôn theo mức độ thành thạo và giữ nguyên tiến độ sau khi khởi động lại.
- **Kho câu sai & Luyện thêm bền vững**: Câu trả lời sai tự động gom vào Sổ câu sai; khi sai chạm ngưỡng, hệ thống tự thêm vào hàng đợi luyện thêm (không mất khi đổi ngày hay khởi động lại).
- **Chế độ chơi & Phần thưởng linh hoạt**: Vượt ải theo nhóm câu, đúng liên tiếp hoặc luyện tập tự do; thưởng phút xem theo độ khó 1–5 sao mà vẫn tuân thủ giới hạn tổng thời gian mỗi ngày.
- **Chấm bài tự luận & viết tay bằng AI hoặc thủ công**: Phụ huynh tự chấm, dùng Agent qua API nội bộ, hoặc kết nối tùy chọn với DeepSeek, Qwen, GLM, Kimi, SiliconFlow hay **Ollama / LM Studio cục bộ**.
- **Tối ưu cho Android TV & Điều khiển từ xa**: Điều hướng D-pad mượt mà, chế độ Tối/Sáng, tự tạm dừng phát video và tắt tiếng nền khi màn hình học xuất hiện, sau đó khôi phục lại trạng thái âm thanh ban đầu khi mở khóa.
- **Bảo vệ chống vượt rào & Ẩn biểu tượng**: Tùy chọn khóa Cài đặt hệ thống (cần mật khẩu phụ huynh để mở tạm), chống gỡ cài đặt bằng Quản trị thiết bị, ẩn biểu tượng trên màn hình chính và tự khởi chạy lại khi bật TV.
- **Tích hợp Nhà thông minh (Home Assistant) & Báo cáo hằng ngày**: Hỗ trợ API cục bộ có token phân quyền và Webhook gửi báo cáo học tập hằng ngày.
- **Hỗ trợ sẵn 12 ngôn ngữ**: Tự động nhận diện ngôn ngữ hệ thống (Tiếng Việt, Tiếng Anh, Trung, Nhật, Hàn, Tây Ban Nha, Pháp, Đức, Nga, Thái, Indonesia...) trên cả TV, điện thoại, ứng dụng phụ huynh và bảng web, đồng thời cho phép đổi thủ công trong Cài đặt.

[Quy tắc chơi](./docs/gameplay.md) · [Tính năng mở rộng](./docs/feature-requests.md) · [Khôi phục nền](./docs/background-recovery.md) · [Hỗ trợ thiết bị](./docs/platform-support.md) · [API Ngân hàng đề & Chấm bài](./docs/ai-api.md) · [Tự động hóa gia đình](./docs/integration.md) · [Tích hợp Home Assistant](./docs/home-assistant.md) · [Quản lý từ xa](./docs/remote-access.md) · [Ngân hàng đề mẫu](./data/banks/open-play.json) · [Định dạng câu hỏi](./docs/question-format.md)

---

## Ảnh chụp màn hình

<div align="center">
<img src="./docs/screenshots/vi/tablet-hub.png" width="780" alt="Trung tâm tự học trên máy tính bảng"><br><sub>Trung tâm tự học · Ôn tập trí nhớ, học lại câu sai, flashcard và luyện đề</sub><br><br>
<img src="./docs/screenshots/vi/tablet-quiz.png" width="780" alt="Luyện đề ngoại tuyến trên máy tính bảng"><br><sub>Học trên máy tính bảng · Công thức LaTeX ngoại tuyến, giọng nói và nhập liệu</sub><br><br>
<img src="./docs/screenshots/vi/tablet-handwriting.png" width="780" alt="Bảng viết tay trên máy tính bảng"><br><sub>Viết tay trực tiếp · Gửi phụ huynh hoặc AI nhận diện ảnh chấm bài</sub><br><br>
<table><tr>
<td align="center"><img src="./docs/screenshots/vi/phone-quiz.png" width="280" alt="Học trên điện thoại"><br><sub>Học trên điện thoại · Dùng chung ngân hàng đề & quy tắc</sub></td>
<td align="center"><img src="./docs/screenshots/vi/parent-review.png" width="280" alt="Phụ huynh chấm bài & AI"><br><sub>Chấm bài & AI tự động chấm</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/vi/tv-quiz.png" width="780" alt="Làm bài trên Android TV">
<br><sub>Học trên Android TV · Chọn đáp án bằng điều khiển từ xa, hỗ trợ đọc câu hỏi</sub>

<br><br>

<img src="./docs/screenshots/vi/tv-flashcard.png" width="780" alt="Flashcard lặp lại ngắt quãng trên TV">
<br><sub>Flashcard lặp lại ngắt quãng · Xem giải thích và tự lên lịch ôn theo độ thành thạo</sub>

<br><br>

<table><tr>
<td align="center"><img src="./docs/screenshots/vi/parent-home.png" width="220" alt="Trang chủ phụ huynh & mở khóa nhanh"><br><sub>Trang chủ · Mở khóa nhanh & lịch sử 7 ngày</sub></td>
<td align="center"><img src="./docs/screenshots/vi/parent-wrongbook.png" width="220" alt="Kho câu sai & luyện thêm"><br><sub>Kho câu sai · Thêm vào luyện thêm một chạm</sub></td>
<td align="center"><img src="./docs/screenshots/vi/parent-ai-generate.png" width="220" alt="AI tạo câu hỏi ôn tập"><br><sub>AI tạo đề · Sinh biến thể từ câu sai</sub></td>
</tr></table>

<br>

<table><tr>
<td align="center"><img src="./docs/screenshots/vi/parent-log.png" width="340" alt="Thống kê và đánh giá học lực"><br><sub>Đánh giá học lực · Độ chín trí nhớ & nắm vững theo môn</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/vi/parent-desktop.png" width="780" alt="Bảng điều khiển phụ huynh trên máy tính"><br><sub>Quản lý trên máy tính · Quy tắc, ngân hàng đề, chấm bài và thống kê tổng quan</sub>

</div>

---

## Phụ huynh có thể thiết lập gì?

| Mục cài đặt | Mô tả |
|---|---|
| Giới hạn xem mỗi ngày | Hết giờ sẽ khóa máy trong ngày và tự đặt lại vào hôm sau |
| Thưởng mỗi lượt học | Hoàn thành một lượt bài tập để mở khóa số phút xem tương ứng |
| Số câu mỗi lượt & Tỷ lệ đạt | Tùy chỉnh độ dài lượt học và tỷ lệ trả lời đúng tối thiểu |
| Giới hạn số lượt mỗi ngày | Hoàn thành đủ số lượt tối đa trong ngày sẽ khóa |
| Khung giờ hoạt động | Chỉ cho xem trong giờ quy định, hoặc chỉ yêu cầu làm bài trong giờ kiểm soát (ngoài giờ xem tự do); hỗ trợ lịch theo tuần, qua đêm và ngày lễ |
| Bảo vệ Cài đặt hệ thống | Chặn vào Cài đặt trong giờ kiểm soát; phụ huynh nhập mật khẩu để mở tạm 2 phút |
| Lặp lại ngắt quãng | Ưu tiên rút các câu đến hạn ôn tập trước khi ra câu mới |
| Ưu tiên câu sai | Câu làm sai được ưu tiên ra lại để củng cố kiến thức |
| Thưởng theo độ khó | Cấu hình thời gian thưởng riêng cho câu hỏi 1–5 sao |
| Phạt luyện thêm khi sai | Tích lũy đủ số câu sai sẽ tự cộng thêm bài vào hàng đợi luyện thêm |
| Chấm tự luận | Phụ huynh tự chấm, Agent hoặc API AI (tùy chỉnh điểm đạt và tiêu chí) |

---

## Ngân hàng đề

- Thêm, xóa câu hỏi ngay trên điện thoại, hiệu lực tức thì
- **Ngân hàng đề trực tuyến**: Trong bảng điều khiển, vào “Ngân hàng đề → Ngân hàng đề trực tuyến” để nhập trực tiếp từ kho đề chia sẻ, hoặc thêm nguồn đề riêng của bạn
- **Xuất JSON** gửi cho phụ huynh khác, đối phương chỉ cần dán vào mục “Nhập” là dùng ngay
- Tích hợp sẵn 50 câu: điền khuyết thơ Đường, cộng trừ trong phạm vi 100, từ vựng tiếng Anh cơ bản
- Cho AI tạo đề hàng loạt: gửi [hướng dẫn API](./docs/ai-api.md) cho các Agent như WorkBuddy / Codex để Agent ghi câu hỏi thẳng vào thiết bị được quản lý

---

## Kiến trúc hoạt động & Bảo mật

```
Ứng dụng trên thiết bị của bé (Bản Mobile hoặc bản TV)
├── Giao diện học tích hợp: Làm bài / Flashcard / Màn hình khóa (chạy ngoại tuyến)
├── Máy chủ HTTP cục bộ: Cổng 8099 trong mạng LAN
└── Cơ sở dữ liệu SQLite cục bộ: Hồ sơ bé + Ngân hàng đề + Lịch sử học tập

Thiết bị của phụ huynh
└── Quét mã QR hoặc mở http://<IP-thiết-bị>:8099/admin/ → Nhập mật khẩu quản trị
```

- **Không máy chủ trung tâm, không tài khoản đám mây**: Toàn bộ dữ liệu nằm trên thiết bị của gia đình bạn.
- **Phiên bản Local-Only**: Khi biên dịch hoặc tải bản Local-Only (`-PlocalOnly=true`), ứng dụng bị khóa cứng không phát sinh bất kỳ kết nối internet công cộng nào (chỉ giao tiếp nội bộ trong mạng LAN).

---

## Câu hỏi thường gặp (FAQ)

**Hỏi: Nếu trẻ tắt buộc ứng dụng thì sao?**  
Đáp: Hãy bật quyền *Hiển thị trên ứng dụng khác*, *Trợ năng* (nếu TV hỗ trợ) và cho phép *Chạy nền / Tự khởi chạy* trong cài đặt hệ thống. Khi mở lại ứng dụng, quyền và trạng thái bảo vệ có thể kiểm tra ngay trong bảng phụ huynh.

**Hỏi: Có hỗ trợ tự khởi chạy khi bật TV không?**  
Đáp: Có. Ứng dụng lắng nghe sự kiện khởi động của Android và nâng cấp gói. Tuy nhiên, một số hãng TV để chế độ chờ khi bấm nút nguồn điều khiển; vui lòng cho phép *Tự khởi chạy* trong trình quản lý của hãng và kiểm tra thực tế theo [hướng dẫn cài đặt](./docs/install.md).

**Hỏi: Hỗ trợ những thiết bị nào?**  
Đáp: Điện thoại, máy tính bảng, Android TV, Google TV và TV Box chạy Android 5.0 trở lên. Xem danh sách thiết bị đã kiểm chứng tại [docs/device-compat.md](./docs/device-compat.md).

**Hỏi: Đổi TV mới có bị mất ngân hàng câu hỏi và cài đặt không?**  
Đáp: Không. Bạn có thể vào *Cài đặt → Thiết bị* để xuất bản sao lưu toàn máy (JSON) và khôi phục sang thiết bị mới.

**Hỏi: Dữ liệu có bị gửi lên mạng không?**  
Đáp: Ngân hàng đề và lịch sử học tập được lưu trên thiết bị được quản lý. Khi bật chấm bài bằng AI, câu hỏi và bài làm sẽ được gửi tới dịch vụ do phụ huynh cấu hình; cấu hình thống kê bên thứ ba có sẵn trong dự án xem thêm tại [thuyết minh thống kê](./docs/analytics.md).

👉 **[Xem thêm toàn bộ câu hỏi thường gặp → Website & FAQ](https://chadyi.github.io/StudyOnTV/en/faq/)**

---

## Công nghệ sử dụng

| Thành phần | Công nghệ |
|---|---|
| Ứng dụng Android gốc | Kotlin, không phụ thuộc thư viện bên thứ ba |
| Giao diện học trên thiết bị | ES5 thuần + CSS (tương thích WebView đời cũ từ Android 5.0) |
| Bảng điều khiển phụ huynh | React + shadcn/ui |
| Lưu trữ cục bộ | SQLite (tích hợp sẵn trên Android) |
| Giao tiếp mạng LAN | Kotlin ServerSocket, HTTP/1.1 |

---

## Góp ý từ cộng đồng

Dự án liên kết và trân trọng cộng đồng [LINUX DO](https://linux.do).

- **xiuweng** (LINUX DO): Đề xuất hỗ trợ quản lý điện thoại, lối vào quản trị ẩn và hàng đợi luyện thêm bền vững qua khởi động lại.
- **free-swimming** (LINUX DO): Đề xuất độ khó theo sao và thời lượng thưởng khác nhau.
- **[Issue #2](https://github.com/chadyi/StudyOnTV/issues/2)**: Bổ sung đổi mật khẩu, cấu hình AI mẫu sẵn, kiểm tra kết nối và tải lười biểu đồ/công thức.
- **[Issue #3](https://github.com/chadyi/StudyOnTV/issues/3)**: Hiển thị đáp án, giải thích và lời động viên ngay dưới câu hỏi, xử lý âm thanh nền tốt hơn.
- **[Issue #4](https://github.com/chadyi/StudyOnTV/issues/4)**: Tách khung giờ sử dụng và giờ kiểm soát, thêm giờ tự do và chống gỡ cài đặt tùy chọn.
- **[Issue #5](https://github.com/chadyi/StudyOnTV/issues/5)**: Bổ sung hướng dẫn tự khởi chạy cùng hệ thống.
- **[@yuandygo](https://github.com/yuandygo)** ([Issue #134](https://github.com/chadyi/StudyOnTV/issues/134)): Tối ưu câu chữ thân thiện với phụ huynh trên trang Quy tắc.
- **[@WillRao](https://github.com/WillRao)** ([Issue #136](https://github.com/chadyi/StudyOnTV/issues/136)): Đề xuất Kho câu sai và chế độ ưu tiên ôn lại câu sai.

---

## Giấy phép

Mã nguồn được cung cấp cho **mục đích sử dụng cá nhân, phi thương mại trong gia đình** theo [LICENSE](./LICENSE). Không cho phép sử dụng thương mại hoặc phân phối lại khi chưa được phép. Các thành phần bên thứ ba giữ nguyên giấy phép riêng tại [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md).
