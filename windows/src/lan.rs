//! Explicit, short-lived LAN session for rest reminders only.
//! Pin is obtained directly from the Android screen, never from the network.
use rustls::{client::danger::{ServerCertVerifier, ServerCertVerified, HandshakeSignatureValid},
    crypto::{verify_tls12_signature, verify_tls13_signature, WebPkiSupportedAlgorithms},
    pki_types::{CertificateDer, ServerName, UnixTime},
    ClientConfig, ClientConnection, DigitallySignedStruct, Error, SignatureScheme, StreamOwned};
use sha2::{Digest, Sha256};
use std::{io::{Read, Write}, net::{Ipv4Addr, SocketAddr, TcpStream}, sync::Arc, time::Duration};

#[derive(Debug)]
struct PinnedCertificate {
    pin: [u8; 32],
    algorithms: WebPkiSupportedAlgorithms,
}
impl ServerCertVerifier for PinnedCertificate {
    fn verify_server_cert(&self, cert: &CertificateDer<'_>, _: &[CertificateDer<'_>],
        _: &ServerName<'_>, _: &[u8], _: UnixTime) -> Result<ServerCertVerified, Error> {
        let actual: [u8; 32] = Sha256::digest(cert.as_ref()).into();
        if actual == self.pin { Ok(ServerCertVerified::assertion()) }
        else { Err(Error::General("Certificate fingerprint mismatch".into())) }
    }
    fn verify_tls12_signature(&self, message: &[u8], cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct) -> Result<HandshakeSignatureValid, Error> {
        verify_tls12_signature(message, cert, dss, &self.algorithms)
    }
    fn verify_tls13_signature(&self, message: &[u8], cert: &CertificateDer<'_>,
        dss: &DigitallySignedStruct) -> Result<HandshakeSignatureValid, Error> {
        verify_tls13_signature(message, cert, dss, &self.algorithms)
    }
    fn supported_verify_schemes(&self) -> Vec<SignatureScheme> {
        self.algorithms.supported_schemes()
    }
}

#[derive(Clone, Copy, Debug)]
pub enum Reminder { Countdown(u16), Daily(u8,u8) }
impl Reminder {
    fn wire(self, code: &str) -> Result<String,String> {
        match self {
            Self::Countdown(m) if (1..=120).contains(&m) => Ok(format!("FC1 {code} {m}\n")),
            Self::Daily(h,m) if h < 24 && m < 60 => Ok(format!("FC2 {code} D {h} {m}\n")),
            _ => Err("Thời gian không hợp lệ".into()),
        }
    }
}
pub fn send_reminder(address: &str, fingerprint: &str, code: &str, minutes: u16) -> Result<(), String> {
    send(address, fingerprint, code, Reminder::Countdown(minutes))
}
pub fn send(address: &str, fingerprint: &str, code: &str, reminder: Reminder) -> Result<(), String> {
    let code = code.trim();
    if code.len()!=32 || !code.bytes().all(|c|c.is_ascii_hexdigit()) { return Err("Mã phiên không hợp lệ".into()); }
    let response=exchange(address,fingerprint,&reminder.wire(code)?,5)?;
    if response=="OK" {Ok(())} else {Err("APK từ chối yêu cầu".into())}
}
pub fn exchange(address: &str, fingerprint: &str, request: &str, timeout_secs:u64) -> Result<String,String> {
    let address: SocketAddr = address.trim().parse().map_err(|_| "Địa chỉ LAN không hợp lệ")?;
    let ip = match address.ip() {
        std::net::IpAddr::V4(ip) if ip.is_private() && ip != Ipv4Addr::UNSPECIFIED => ip,
        _ => return Err("Chỉ chấp nhận IPv4 riêng trong LAN".into()),
    };
    if address.port()==0 || request.len()>160 || !request.ends_with('\n') {return Err("Tham số không hợp lệ".into());}
    let pin: [u8;32] = hex::decode(fingerprint.trim()).map_err(|_| "Chứng chỉ không hợp lệ")?.try_into().map_err(|_| "Chứng chỉ không hợp lệ")?;
    let provider = rustls::crypto::ring::default_provider();
    let algorithms = provider.signature_verification_algorithms;
    let cfg = ClientConfig::builder_with_provider(Arc::new(provider))
        .with_safe_default_protocol_versions().map_err(|_| "Không tạo được TLS")?
        .dangerous().with_custom_certificate_verifier(Arc::new(PinnedCertificate { pin, algorithms }))
        .with_no_client_auth();
    let name = ServerName::IpAddress(std::net::IpAddr::V4(ip).into());
    let conn = ClientConnection::new(Arc::new(cfg), name).map_err(|_| "Không tạo được phiên TLS")?;
    let socket = TcpStream::connect_timeout(&address, Duration::from_secs(4)).map_err(|_| "Không kết nối được APK")?;
    socket.set_read_timeout(Some(Duration::from_secs(timeout_secs))).map_err(|_| "Lỗi socket")?;
    socket.set_write_timeout(Some(Duration::from_secs(5))).map_err(|_| "Lỗi socket")?;
    let mut stream = StreamOwned::new(conn, socket);
    stream.write_all(request.as_bytes()).map_err(|_| "TLS hoặc chứng chỉ không hợp lệ")?;
    stream.flush().map_err(|_| "Không gửi được lệnh")?;
    let mut response=Vec::new();
    let deadline=std::time::Instant::now()+Duration::from_secs(timeout_secs);
    for _ in 0..160 {
        if std::time::Instant::now()>=deadline {return Err("Hết thời gian xác nhận".into());}
        stream.sock.set_read_timeout(Some(deadline.saturating_duration_since(std::time::Instant::now()).max(Duration::from_millis(1)))).map_err(|_| "Lỗi socket")?;
        let mut b=[0u8];
        stream.read_exact(&mut b).map_err(|_| "Chưa nhận xác nhận từ APK")?;
        if b[0]==b'\n' {return String::from_utf8(response).map_err(|_|"Phản hồi không hợp lệ".into());}
        if !(32..=126).contains(&b[0]) {break;}
        response.push(b[0]);
    }
    Err("Phản hồi không hợp lệ".into())
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn rejects_public_and_invalid_addresses_before_connecting() {
        let pin = "00".repeat(32);
        let code = "11".repeat(16);
        for address in ["8.8.8.8:443", "127.0.0.1:1234", "[::1]:1234", "192.168.1.2:0", "bad"] {
            assert!(send_reminder(address, &pin, &code, 15).is_err());
        }
    }
    #[test]
    fn daily_wire_format_and_bounds() {
        assert_eq!(Reminder::Daily(20,30).wire("token").unwrap(), "FC2 token D 20 30\n");
        assert!(Reminder::Daily(24,0).wire("token").is_err());
        assert!(Reminder::Daily(0,60).wire("token").is_err());
    }
    #[test]
    fn rejects_malformed_pin_token_and_duration() {
        let pin = "00".repeat(32);
        let code = "11".repeat(16);
        let address = "192.168.1.2:4567";
        assert!(send_reminder(address, "bad", &code, 15).is_err());
        assert!(send_reminder(address, &pin, "1234", 15).is_err());
        assert!(send_reminder(address, &pin, &code, 0).is_err());
        assert!(send_reminder(address, &pin, &code, 121).is_err());
    }
}
