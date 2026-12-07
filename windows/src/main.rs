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
    applied_theme: Option<(String,bool)>,
    #[cfg(feature="ui-capture")]
    capture: Option<(PathBuf,u32)>,
    tab: usize,
    show_connection: bool,
    rename_open: bool,
    rename_value: String,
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
        #[cfg(feature="ui-capture")]
        let (capture,tab) = {
            if let Some(path)=std::env::var_os("FC_TEST_SCREENSHOT") {
                config=Preferences::default();
                config.theme=if std::env::var("FC_TEST_THEME").as_deref()==Ok("dark") {"dark".into()} else {"light".into()};
                let tab=std::env::var("FC_TEST_TAB").ok().and_then(|v|v.parse::<usize>().ok()).unwrap_or(0).min(5);
                (Some((PathBuf::from(path),0)),tab)
            } else { (None,0) }
        };
        #[cfg(not(feature="ui-capture"))]
        let tab=0;
        Self { page: 0, applied_theme: None,
            #[cfg(feature="ui-capture")]
            capture,
            tab, show_connection: false, rename_open: false, rename_value: String::new(), config, file, notice: String::new(), address: String::new(),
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
    fn selected(&self) -> bool {
        self.config.devices.iter().any(|d| d.fingerprint == self.fingerprint)
    }
    fn dashboard(&mut self, ui: &mut egui::Ui) {
        ui.horizontal(|ui| {
            ui.vertical(|ui| {
                ui.small("Thiết bị / Chi tiết");
                ui.label(egui::RichText::new(if self.alias.is_empty() { "Thiết bị gia đình" } else { &self.alias }).size(24.0).strong());
                ui.small(if self.selected() { "Đã ghi nhớ · cần phiên LAN mới" } else { "Chưa chọn thiết bị đã xác thực" });
            });
            ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| {
                if ui.add_enabled(self.pending.is_none(), egui::Button::new(egui::RichText::new("Nhắc nghỉ").strong()).fill(accent(ui))).clicked() { self.show_connection = true; }
                if ui.add_enabled(self.selected(), egui::Button::new("Đổi tên")).clicked() { self.rename_value = self.alias.clone(); self.rename_open = true; }
                if ui.button("Danh sách thiết bị").clicked() { self.tab = 5; }
            });
        });
        ui.add_space(12.0);
        ui.horizontal_wrapped(|ui| {
            for (i, name) in ["Tổng quan","Phần cứng & pin","Ứng dụng","Lưu lượng mạng","Lịch sử","Cài đặt thiết bị"].iter().enumerate() {
                if tab_button(ui,self.tab==i,name).clicked() { self.tab=i; }
            }
        });
        ui.separator();
        ui.add_space(8.0);
        card(ui, |ui| { ui.small("Dữ liệu thiết bị: chưa chia sẻ từ Android · Không có số liệu từ xa"); });
        ui.add_space(10.0);
        match self.tab {
            0 => {
                metrics(ui, &["Thời gian sử dụng hôm nay","Pin hiện tại","Wi-Fi hôm nay","Dữ liệu di động"]);
                ui.add_space(10.0);
                ui.columns(2, |cols| {
                    card(&mut cols[0], |ui| { section(ui,"Ứng dụng sử dụng nhiều"); empty(ui,"Xem thống kê đã cấp quyền trên APK",120.0); });
                    card(&mut cols[1], |ui| {
                        section(ui,"Trạng thái quản lý");
                        pair(ui,"Lịch tiếp theo","Xem trên Android");
                        pair(ui,"Phiên LAN","Cần xác nhận");
                        pair(ui,"Thống kê","Cục bộ");
                        if ui.button("Xem lịch tự động").clicked() { self.page=1; }
                    });
                });
                ui.add_space(10.0);
                chart_empty(ui,"Thời gian sử dụng 7 ngày");
            }
            1 => ui.columns(2, |cols| {
                card(&mut cols[0], |ui| { section(ui,"Thông tin thiết bị"); for k in ["Hãng / Model","Phiên bản Android","Kiến trúc CPU","RAM tổng","RAM khả dụng","Bộ nhớ","Bộ nhớ còn trống"] { pair(ui,k,"—"); } });
                card(&mut cols[1], |ui| { section(ui,"Pin & trạng thái"); for k in ["Mức pin","Nhiệt độ","Điện áp","Đang sạc","Tình trạng","Cập nhật"] { pair(ui,k,"—"); } });
            }),
            2 => card(ui, |ui| { section(ui,"Thời gian sử dụng ứng dụng · Hôm nay"); empty(ui,"Thống kê và giới hạn ứng dụng được quản lý trực tiếp trên APK.",160.0); }),
            3 => {
                metrics(ui,&["Wi-Fi tải xuống","Wi-Fi tải lên","Di động tải xuống","Di động tải lên"]);
                ui.add_space(10.0);
                card(ui, |ui| { section(ui,"Kết nối hiện tại"); pair(ui,"IP nội bộ","Chỉ hiện trong phiên"); pair(ui,"Chất lượng Wi-Fi","—"); pair(ui,"Phạm vi dữ liệu","Tổng cục bộ trên Android"); pair(ui,"Trạng thái","Không đồng bộ từ xa"); });
            }
            4 => { chart_empty(ui,"7 ngày gần nhất"); ui.add_space(10.0); card(ui, |ui| { section(ui,"Dữ liệu theo ngày"); ui.columns(5,|cols| { for (c,t) in cols.iter_mut().zip(["Ngày","Sử dụng","Wi-Fi","Di động","Trạng thái"]) { c.strong(t); } }); ui.separator(); empty(ui,"Lịch sử được lưu trên Android.",70.0); }); }
            _ => {
                ui.columns(2, |cols| {
                    card(&mut cols[0], |ui| { section(ui,"Thống kê & lưu trữ"); pair(ui,"Lưu lịch sử","Cài trên APK"); pair(ui,"Thu thập thống kê","Cần đồng ý"); pair(ui,"Đồng bộ","Không sử dụng"); });
                    card(&mut cols[1], |ui| { section(ui,"An toàn & kết nối"); pair(ui,"Mất mạng","Không khóa"); pair(ui,"Lịch ngoại tuyến","Lịch nhắc trên APK"); pair(ui,"Phiên LAN","120 giây"); });
                });
                ui.add_space(10.0);
                self.devices(ui);
            }
        }
        ui.add_space(12.0);
        if !self.result.is_empty() { ui.label(&self.result); }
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
                    if ui.add_enabled(self.pending.is_none(),egui::Button::new("Quên thiết bị")).clicked() { delete = Some(i); }
                });
            });
        }
        if let Some(i) = choose {
            let d = &self.config.devices[i];
            self.alias = d.alias.clone();
            self.fingerprint = d.fingerprint.clone();
            self.address.clear(); self.code.clear(); self.result.clear(); self.tab=0;
        }
        if let Some(i) = delete {
            if self.config.devices[i].fingerprint==self.fingerprint {
                self.fingerprint.clear(); self.alias.clear(); self.code.clear(); self.address.clear(); self.result.clear(); self.rename_open=false;
            }
            self.config.devices.remove(i); changed = true;
        }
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
        #[cfg(feature="ui-capture")]
        if let Some((path, frames))=&mut self.capture {
            if let Some(image)=ctx.input(|i|i.events.iter().find_map(|e|match e { egui::Event::Screenshot {image,..}=>Some(image.clone()),_=>None })) {
                let bytes:Vec<u8>=image.pixels.iter().flat_map(|p|p.to_array()).collect();
                if let Err(e)=image::save_buffer(path,&bytes,image.size[0] as u32,image.size[1] as u32,image::ColorType::Rgba8) { panic!("capture failed: {e}"); }
                ctx.send_viewport_cmd(egui::ViewportCommand::Close);
                return;
            }
            *frames+=1;
            if *frames==5 { ctx.send_viewport_cmd(egui::ViewportCommand::Screenshot); }
            ctx.request_repaint_after(std::time::Duration::from_millis(100));
        }
        ctx.set_theme(match self.config.theme.as_str() {
            "light" => egui::ThemePreference::Light,
            "dark" => egui::ThemePreference::Dark,
            _ => egui::ThemePreference::System,
        });
        let palette=(self.config.theme.clone(),ctx.style().visuals.dark_mode);
        if self.applied_theme.as_ref()!=Some(&palette) { apply_palette(ctx); self.applied_theme=Some(palette); }
        /*egui::TopBottomPanel::top("header").show(ctx, |ui| {
            ui.add_space(10.0);
            ui.horizontal(|ui| { ui.heading("Family Control"); ui.separator(); ui.label("Quản lý thời gian · LAN nội bộ"); });
            ui.add_space(10.0);
        });
        */
        egui::TopBottomPanel::bottom("footer").show(ctx, |ui| {
            ui.horizontal(|ui| { ui.small("Phát triển hệ thống bởi tamnv2"); ui.separator(); ui.with_layout(egui::Layout::right_to_left(egui::Align::Center), |ui| { ui.small("Family Control · 1.0.0-rc.3"); }); });
        });
        egui::SidePanel::left("navigation").exact_width(175.0).show(ctx, |ui| {
            ui.add_space(16.0);
            ui.horizontal(|ui| {
                let (r,_) = ui.allocate_exact_size(egui::vec2(30.0,30.0),egui::Sense::hover());
                ui.painter().rect_filled(r,7.0,accent(ui));
                ui.painter().text(r.center(),egui::Align2::CENTER_CENTER,"FC",egui::FontId::proportional(13.0),egui::Color32::WHITE);
                ui.vertical(|ui| { ui.strong("Family Control"); ui.small("Quản lý thời gian"); });
            });
            ui.add_space(22.0);
            for (i,name) in ["Thiết bị", "Lịch tự động", "Cài đặt", "Thông tin"].iter().enumerate() {
                let b = egui::Button::new(egui::RichText::new(*name).strong()).fill(if self.page==i { ui.visuals().selection.bg_fill } else { egui::Color32::TRANSPARENT });
                if ui.add_sized([ui.available_width(),32.0],b).clicked() { self.page=i; self.code.clear(); }
                ui.add_space(4.0);
            }
            ui.with_layout(egui::Layout::bottom_up(egui::Align::Min),|ui| {
                ui.small("Chỉ kết nối theo phiên");
                ui.label(egui::RichText::new("Mạng nội bộ").strong());
                ui.separator();
            });
        });
        egui::CentralPanel::default().show(ctx, |ui| {
            egui::ScrollArea::vertical().show(ui, |ui| match self.page {
                0 => { self.dashboard(ui); }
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
        if self.show_connection {
            let mut open=true;
            egui::Window::new("Nhắc nghỉ ngơi qua LAN").open(&mut open).collapsible(false).resizable(true).default_width(440.0)
                .anchor(egui::Align2::CENTER_CENTER,egui::Vec2::ZERO).show(ctx,|ui| self.connection(ui,ctx,false));
            if !open { self.show_connection=false; self.code.clear(); }
        }
        if self.rename_open {
            let mut close=false;
            egui::Window::new("Đổi tên ghi nhớ").collapsible(false).resizable(false).default_width(340.0)
                .anchor(egui::Align2::CENTER_CENTER,egui::Vec2::ZERO).show(ctx,|ui| {
                    ui.label("Tên thiết bị");
                    ui.add(egui::TextEdit::singleline(&mut self.rename_value).char_limit(60).desired_width(320.0));
                    ui.small("Chỉ đổi biệt danh; chứng chỉ xác thực không đổi.");
                    ui.horizontal(|ui| {
                        if ui.button("Hủy").clicked() { close=true; }
                        if ui.button("Xác nhận").clicked() && !self.rename_value.trim().is_empty() {
                            self.alias=self.rename_value.trim().to_owned();
                            if let Some(d)=self.config.devices.iter_mut().find(|d| d.fingerprint==self.fingerprint) { d.alias=self.alias.clone(); }
                            self.save(); close=true;
                        }
                    });
                });
            if close { self.rename_open=false; }
        }
    }
}
fn rgb(r:u8,g:u8,b:u8)->egui::Color32 { egui::Color32::from_rgb(r,g,b) }
fn accent(ui:&egui::Ui)->egui::Color32 { if ui.visuals().dark_mode { rgb(91,139,223) } else { rgb(35,86,187) } }
fn apply_palette(ctx:&egui::Context) {
    let dark=ctx.style().visuals.dark_mode;
    let mut v=if dark { egui::Visuals::dark() } else { egui::Visuals::light() };
    v.panel_fill=if dark { rgb(18,25,34) } else { rgb(243,246,250) };
    v.window_fill=if dark { rgb(24,33,44) } else { egui::Color32::WHITE };
    v.faint_bg_color=if dark { rgb(35,48,62) } else { rgb(231,237,244) };
    v.selection.bg_fill=if dark { rgb(40,63,99) } else { rgb(224,234,254) };
    v.selection.stroke=egui::Stroke::new(1.0,if dark { rgb(152,188,255) } else { rgb(31,83,180) });
    ctx.set_visuals(v);
    ctx.style_mut(|s| { s.spacing.item_spacing=egui::vec2(8.0,8.0); s.spacing.button_padding=egui::vec2(10.0,6.0); });
}
fn card(ui:&mut egui::Ui, body:impl FnOnce(&mut egui::Ui)) {
    let fill=ui.visuals().window_fill;
    let stroke=if ui.visuals().dark_mode { rgb(44,59,76) } else { rgb(215,224,235) };
    egui::Frame::none().fill(fill).stroke(egui::Stroke::new(1.0,stroke)).rounding(egui::Rounding::same(8.0)).inner_margin(egui::Margin::same(12.0)).show(ui,|ui| { ui.set_min_width(ui.available_width()); body(ui); });
}
fn section(ui:&mut egui::Ui,t:&str) { ui.label(egui::RichText::new(t).size(15.0).strong()); ui.separator(); }
fn pair(ui:&mut egui::Ui,k:&str,v:&str) { ui.horizontal(|ui| { ui.strong(k); ui.with_layout(egui::Layout::right_to_left(egui::Align::Center),|ui| { ui.label(v); }); }); ui.separator(); }
fn empty(ui:&mut egui::Ui,text:&str,h:f32) { ui.allocate_ui_with_layout(egui::vec2(ui.available_width(),h),egui::Layout::centered_and_justified(egui::Direction::TopDown),|ui| { ui.label(egui::RichText::new(text).weak()); }); }
fn metrics(ui:&mut egui::Ui,names:&[&str;4]) { ui.columns(4,|cols| { for (i,c) in cols.iter_mut().enumerate() { card(c,|ui| { ui.small(names[i]); ui.label(egui::RichText::new("—").size(25.0).strong()); ui.small("Chưa có dữ liệu"); }); } }); }
fn chart_empty(ui:&mut egui::Ui,title:&str) { card(ui,|ui| { section(ui,title); empty(ui,"Chưa có dữ liệu chia sẻ",110.0); ui.columns(7,|cols| { for (i,c) in cols.iter_mut().enumerate() { c.vertical_centered(|ui| { ui.small(format!("N-{}",6-i)); }); } }); }); }
fn tab_button(ui:&mut egui::Ui,active:bool,name:&str)->egui::Response { ui.add(egui::Button::new(egui::RichText::new(name).strong()).fill(if active {ui.visuals().selection.bg_fill} else {egui::Color32::TRANSPARENT})) }
fn main() -> eframe::Result<()> {
    let options = eframe::NativeOptions {
        viewport: egui::ViewportBuilder::default().with_inner_size([1080.0,760.0]).with_min_inner_size([760.0,480.0]),
        ..Default::default()
    };
    eframe::run_native("Family Control",options,Box::new(|cc| Ok(Box::new(FamilyApp::new(cc)))))
}
