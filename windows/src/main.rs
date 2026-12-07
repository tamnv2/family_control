#![cfg_attr(target_os = "windows", windows_subsystem = "windows")]
use eframe::egui;
use serde::{Deserialize, Serialize};
use std::{fs, path::PathBuf, sync::mpsc};
mod lan;

#[derive(Serialize, Deserialize, Clone)]
struct Device {
    alias: String,
    fingerprint: String,
}
#[derive(Serialize, Deserialize, Clone)]
#[serde(default)]
struct Preferences {
    theme: String,
    devices: Vec<Device>,
}
impl Default for Preferences {
    fn default() -> Self { Self { theme: "system".into(), devices: vec![] } }
}
struct FamilyApp {
    page: usize,
    config: Preferences,
    file: Option<PathBuf>,
    notice: String,
    address: String,
    fingerprint: String,
    code: String,
    alias: String,
    minutes: u16,
    hour: u8,
    minute: u8,
    result: String,
    pending: Option<mpsc::Receiver<(Result<(), String>, String, String)>>,
}
impl FamilyApp {
    fn new(cc: &eframe::CreationContext<'_>) -> Self {
        let mut fonts = egui::FontDefinitions::default();
        if let Some(root) = std::env::var_os("WINDIR") {
            if let Ok(bytes) = fs::read(PathBuf::from(root).join("Fonts").join("segoeui.ttf")) {
                fonts.font_data.insert("segoe".into(), egui::FontData::from_owned(bytes));
                fonts.families.entry(egui::FontFamily::Proportional).or_default().insert(0, "segoe".into());
                cc.egui_ctx.set_fonts(fonts);
            }
        }
        let file = std::env::var_os("LOCALAPPDATA").map(|d| PathBuf::from(d).join("FamilyControl").join("preview-settings.json"));
        let mut config: Preferences = file.as_ref().and_then(|p| fs::read(p).ok())
            .and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default();
        config.devices.retain(|d| d.fingerprint.len() == 64 && d.fingerprint.bytes().all(|b| b.is_ascii_hexdigit()));
        config.devices.truncate(100);
        Self { page: 0, config, file, notice: String::new(), address: String::new(),
            fingerprint: String::new(), code: String::new(), alias: String::new(), minutes: 30,
            hour: 20, minute: 30, result: String::new(), pending: None }
    }
    fn save(&mut self) {
        let result = (|| -> Result<(), Box<dyn std::error::Error>> {
            let path = self.file.as_ref().ok_or("Không xác định được thư mục dữ liệu")?;
            fs::create_dir_all(path.parent().ok_or("Đường dẫn không hợp lệ")?)?;
            fs::write(path, serde_json::to_vec_pretty(&self.config)?)?;
            Ok(())
        })();
        self.notice = match result { Ok(()) => "Đã lưu trên máy tính.".into(), Err(e) => format!("Không lưu được: {e}") };
    }
    fn connection(&mut self, ui: &mut egui::Ui, ctx: &egui::Context, daily: bool) {
        ui.group(|ui| {
            ui.strong(if daily { "Đặt lịch hằng ngày trên Android" } else { "Gửi nhắc nghỉ ngơi một lần" });
            ui.label(if daily {
                "Trên APK, mở riêng phiên nhận lịch hằng ngày. Lịch chỉ được đặt sau khi xác thực; người dùng có thể hủy tại thiết bị."
            } else {
                "Trên APK, mở phiên nhận nhắc một lần. Phiên tự đóng sau 120 giây."
            });
            ui.add_space(8.0);
            ui.add_enabled_ui(self.pending.is_none(), |ui| {
                ui.label("Tên ghi nhớ (tùy chọn)");
                ui.add(egui::TextEdit::singleline(&mut self.alias).char_limit(60));
                ui.label("Địa chỉ IPv4:port hiển thị trên APK");
                ui.add(egui::TextEdit::singleline(&mut self.address).char_limit(64));
                ui.label("Mã xác thực chứng chỉ (64 ký tự)");
                ui.add(egui::TextEdit::singleline(&mut self.fingerprint).char_limit(64));
                ui.label("Mã phiên mới (32 ký tự)");
                ui.add(egui::TextEdit::singleline(&mut self.code).password(true).char_limit(32));
                if daily {
                    ui.horizontal(|ui| {
                        ui.add(egui::DragValue::new(&mut self.hour).range(0..=23).prefix("Giờ "));
                        ui.add(egui::DragValue::new(&mut self.minute).range(0..=59).prefix("Phút "));
                        ui.strong(format!("{:02}:{:02}", self.hour, self.minute));
                    });
                } else {
                    ui.add(egui::Slider::new(&mut self.minutes, 1..=120).text("Nhắc sau (phút)"));
                }
                if ui.button(if daily { "Gửi lịch hằng ngày" } else { "Gửi nhắc nghỉ ngơi" }).clicked() {
                    let address = self.address.clone();
                    let pin = self.fingerprint.trim().to_ascii_lowercase();
                    let code = std::mem::take(&mut self.code);
                    let alias = self.alias.trim().to_string();
                    let reminder = if daily { lan::Reminder::Daily(self.hour, self.minute) } else { lan::Reminder::Countdown(self.minutes) };
                    let (tx, rx) = mpsc::channel();
                    self.pending = Some(rx);
                    self.result = "Đang gửi yêu cầu...".into();
                    let repaint = ctx.clone();
                    std::thread::spawn(move || {
                        let result = lan::send(&address, &pin, &code, reminder);
                        let _ = tx.send((result, pin, alias));
                        repaint.request_repaint();
                    });
                }
            });
            ui.label(&self.result);
            ui.small("Không lưu mã phiên hoặc IP. Phải mở phiên mới trên APK cho lần tiếp theo. ACK chỉ xác nhận đã đặt lịch, không xác nhận thông báo đã hiển thị.");
        });
    }
    fn devices(&mut self, ui: &mut egui::Ui) {
        ui.heading("Thiết bị ghi nhớ");
        ui.small("Chỉ ghi nhớ biệt danh và chứng chỉ đã xác thực; không theo dõi trạng thái trực tuyến.");
        if self.config.devices.is_empty() { ui.label("Chưa có thiết bị đã xác thực."); }
        let mut choose = None;
        let mut delete = None;
        let mut changed = false;
        for (i, device) in self.config.devices.iter_mut().enumerate() {
            ui.group(|ui| {
                ui.horizontal(|ui| {
                    ui.label("Tên");
                    if ui.add(egui::TextEdit::singleline(&mut device.alias).char_limit(60)).changed() { changed = true; }
                });
                ui.small(&device.fingerprint);
                ui.horizontal(|ui| {
                    if ui.add_enabled(self.pending.is_none(), egui::Button::new("Chọn")).clicked() { choose = Some(i); }
                    if ui.button("Quên thiết bị").clicked() { delete = Some(i); }
                });
            });
        }
        if let Some(i) = choose {
            let d = &self.config.devices[i];
            self.alias = d.alias.clone();
            self.fingerprint = d.fingerprint.clone();
            self.address.clear(); self.code.clear(); self.result.clear();
        }
        if let Some(i) = delete { self.config.devices.remove(i); changed = true; }
        if changed { self.save(); }
    }
}
impl eframe::App for FamilyApp {
    fn update(&mut self, ctx: &egui::Context, _: &mut eframe::Frame) {
        if let Some(rx) = &self.pending {
            match rx.try_recv() {
                Ok((result,pin,alias)) => {
                    self.pending = None;
                    match result {
                        Ok(()) => {
                            self.result = "APK đã xác nhận đặt nhắc nghỉ ngơi.".into();
                            if !alias.is_empty() {
                                if let Some(d) = self.config.devices.iter_mut().find(|d| d.fingerprint == pin) { d.alias = alias; }
                                else if self.config.devices.len() < 100 { self.config.devices.push(Device { alias, fingerprint: pin }); }
                                self.save();
                            }
                        },
                        Err(e) => self.result = e,
                    }
                },
                Err(mpsc::TryRecvError::Disconnected) => { self.pending = None; self.result = "Phiên đã kết thúc.".into(); },
                Err(mpsc::TryRecvError::Empty) => ctx.request_repaint_after(std::time::Duration::from_millis(250)),
            }
        }
        ctx.set_theme(match self.config.theme.as_str() {
            "light" => egui::ThemePreference::Light,
            "dark" => egui::ThemePreference::Dark,
            _ => egui::ThemePreference::System,
        });
        egui::TopBottomPanel::top("header").show(ctx, |ui| {
            ui.add_space(10.0);
            ui.horizontal(|ui| { ui.heading("Family Control"); ui.separator(); ui.label("Quản lý thời gian · LAN nội bộ"); });
            ui.add_space(10.0);
        });
        egui::TopBottomPanel::bottom("footer").show(ctx, |ui| {
            ui.horizontal(|ui| { ui.small("Phát triển hệ thống bởi tamnv2"); ui.separator(); ui.small("1.0.0 · ứng viên kiểm thử"); });
        });
        egui::SidePanel::left("navigation").exact_width(175.0).show(ctx, |ui| {
            ui.add_space(12.0);
            for (i,name) in ["Thiết bị", "Lịch nhắc", "Cài đặt", "Thông tin"].iter().enumerate() {
                if ui.selectable_value(&mut self.page,i,*name).clicked() { self.code.clear(); }
                ui.add_space(8.0);
            }
        });
        egui::CentralPanel::default().show(ctx, |ui| {
            egui::ScrollArea::vertical().show(ui, |ui| match self.page {
                0 => { self.devices(ui); ui.add_space(16.0); self.connection(ui,ctx,false); }
                1 => { ui.heading("Lịch nghỉ hằng ngày"); self.connection(ui,ctx,true); }
                2 => {
                    ui.heading("Cài đặt");
                    ui.horizontal(|ui| {
                        ui.label("Giao diện");
                        for (v,label) in [("system","Tự động"),("light","Sáng"),("dark","Tối")] {
                            ui.radio_value(&mut self.config.theme,v.to_owned(),label);
                        }
                    });
                    if ui.button("Lưu").clicked() { self.save(); }
                    ui.label("Thống kê, thời gian lưu và giới hạn ứng dụng được quản lý cục bộ trên Android.");
                }
                _ => {
                    ui.heading("Thông tin phần mềm");
                    ui.label("Family Control hỗ trợ phụ huynh nhắc nghỉ ngơi và quản lý thời gian một cách minh bạch.");
                    ui.label("Không cloud, không theo dõi bí mật, không chặn gỡ cài đặt. Chỉ gửi nhắc nghỉ ngơi qua phiên LAN được mở tại Android.");
                    ui.label("Bản ứng viên chưa xác minh trên thiết bị thật. Windows EXE chưa có chữ ký Authenticode.");
                    ui.hyperlink_to("Mã nguồn GitHub", "https://github.com/tamnv2/family_control");
                }
            });
            ui.small(&self.notice);
        });
    }
}
fn main() -> eframe::Result<()> {
    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default().with_inner_size([1080.0,760.0]).with_min_inner_size([760.0,480.0]),
        ..Default::default()
    };
    eframe::run_native("Family Control",options,Box::new(|cc| Ok(Box::new(FamilyApp::new(cc)))))
}
