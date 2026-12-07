#![cfg_attr(target_os = "windows", windows_subsystem = "windows")]
use eframe::egui;
use serde::{Deserialize, Serialize};
use std::{fs, path::PathBuf};

#[derive(Serialize, Deserialize, Clone)]
#[serde(default)]
struct Preferences {
    theme: String,
    retention_days: u32,
    sync_minutes: u32,
}
impl Default for Preferences {
    fn default() -> Self {
        Self { theme: "system".into(), retention_days: 30, sync_minutes: 15 }
    }
}
struct FamilyApp {
    page: usize,
    config: Preferences,
    file: Option<PathBuf>,
    notice: String,
}
impl FamilyApp {
    fn new(cc: &eframe::CreationContext<'_>) -> Self {
        let mut fonts = egui::FontDefinitions::default();
        if let Some(root) = std::env::var_os("WINDIR") {
            let path = PathBuf::from(root).join("Fonts").join("segoeui.ttf");
            if let Ok(bytes) = fs::read(path) {
                fonts.font_data.insert("segoe".into(), egui::FontData::from_owned(bytes));
                fonts.families.entry(egui::FontFamily::Proportional).or_default().insert(0, "segoe".into());
                cc.egui_ctx.set_fonts(fonts);
            }
        }
        let file = std::env::var_os("LOCALAPPDATA").map(|d| PathBuf::from(d).join("FamilyControl").join("preview-settings.json"));
        let config = file.as_ref().and_then(|f| fs::read(f).ok()).and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default();
        Self { page: 0, config, file, notice: String::new() }
    }
    fn save(&mut self) {
        let result = (|| -> Result<(), Box<dyn std::error::Error>> {
            let path = self.file.as_ref().ok_or("Không xác định được thư mục dữ liệu")?;
            let parent = path.parent().ok_or("Đường dẫn không hợp lệ")?;
            fs::create_dir_all(parent)?;
            fs::write(path, serde_json::to_vec_pretty(&self.config)?)?;
            Ok(())
        })();
        self.notice = match result {
            Ok(()) => "Đã lưu tùy chọn trên máy này.".into(),
            Err(e) => format!("Không thể lưu: {e}"),
        };
    }
}
impl eframe::App for FamilyApp {
    fn update(&mut self, ctx: &egui::Context, _: &mut eframe::Frame) {
        let preference = match self.config.theme.as_str() {
            "light" => egui::ThemePreference::Light,
            "dark" => egui::ThemePreference::Dark,
            _ => egui::ThemePreference::System,
        };
        ctx.set_theme(preference);
        egui::TopBottomPanel::top("header").show(ctx, |ui| {
            ui.add_space(10.0);
            ui.horizontal(|ui| {
                ui.heading("Family Control");
                ui.separator();
                ui.label("Bản phát triển · chưa kết nối thiết bị");
            });
            ui.add_space(10.0);
        });
        egui::TopBottomPanel::bottom("footer").show(ctx, |ui| {
            ui.horizontal(|ui| {
                ui.small("Phát triển hệ thống bởi tamnv2");
                ui.separator();
                ui.small("1.0.0-dev");
            });
        });
        egui::SidePanel::left("navigation").exact_width(190.0).show(ctx, |ui| {
            ui.add_space(12.0);
            for (i, name) in ["Thiết bị", "Lịch tự động", "Cài đặt", "Thông tin"].iter().enumerate() {
                ui.selectable_value(&mut self.page, i, *name);
                ui.add_space(8.0);
            }
        });
        egui::CentralPanel::default().show(ctx, |ui| {
            egui::ScrollArea::vertical().show(ui, |ui| match self.page {
                0 => {
                    ui.heading("Thiết bị");
                    ui.label("Chưa có thiết bị đã ghép nối.");
                    ui.add_space(16.0);
                    ui.group(|ui| {
                        ui.strong("Kết nối Wi-Fi / LAN");
                        ui.label("Transport xác thực chưa được tích hợp. Không gửi lệnh hoặc thu thập dữ liệu.");
                        ui.add_enabled(false, egui::Button::new("Tìm thiết bị"));
                    });
                }
                1 => {
                    ui.heading("Lịch tự động");
                    ui.label("Chưa có thiết bị để áp dụng lịch. Tính năng chưa tích hợp.");
                    ui.add_enabled(false, egui::Button::new("Thêm lịch"));
                }
                2 => {
                    ui.heading("Cài đặt");
                    ui.label("Các tùy chọn dưới đây chỉ lưu trên máy tính; chưa áp dụng sang Android.");
                    ui.add_space(12.0);
                    ui.horizontal(|ui| {
                        ui.label("Giao diện");
                        for (v, label) in [("system", "Tự động"), ("light", "Sáng"), ("dark", "Tối")] {
                            ui.radio_value(&mut self.config.theme, v.to_owned(), label);
                        }
                    });
                    ui.add(egui::Slider::new(&mut self.config.retention_days, 1..=365).text("Ngày lưu lịch sử"));
                    egui::ComboBox::from_label("Chu kỳ đồng bộ dự kiến")
                        .selected_text(format!("{} phút", self.config.sync_minutes))
                        .show_ui(ui, |ui| {
                            for n in [15, 30, 60, 120] {
                                ui.selectable_value(&mut self.config.sync_minutes, n, format!("{n} phút"));
                            }
                        });
                    if ui.button("Lưu cài đặt").clicked() { self.save(); }
                    ui.label(&self.notice);
                }
                _ => {
                    ui.heading("Thông tin phần mềm");
                    ui.label("Family Control hỗ trợ phụ huynh quản lý thời gian sử dụng thiết bị gia đình.");
                    ui.label("Bản phát triển hiện tại chưa có kết nối điều khiển hoặc truyền dữ liệu.");
                    ui.label("Không ngụy trang, không chống gỡ cài đặt, không gửi dữ liệu lên máy chủ ngoài.");
                    ui.hyperlink_to("Mã nguồn GitHub", "https://github.com/tamnv2/family_control");
                }
            });
        });
    }
}
fn main() -> eframe::Result<()> {
    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default().with_inner_size([1024.0, 680.0]).with_min_inner_size([760.0, 480.0]),
        ..Default::default()
    };
    eframe::run_native("Family Control", options, Box::new(|cc| Ok(Box::new(FamilyApp::new(cc)))))
}
