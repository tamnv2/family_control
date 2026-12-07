use crate::lan;
use ring::{pbkdf2, rand::{SecureRandom,SystemRandom}};
use sha2::{Digest,Sha256};
use serde::{Serialize,Deserialize};
use std::{net::{UdpSocket,SocketAddr,Ipv4Addr},time::{Duration,Instant},num::NonZeroU32};

pub const PORT:u16=45872;
#[derive(Clone,Debug)]
pub struct Found {pub alias:String,pub pin:String,pub address:String,pub paired:bool}
pub fn random_hex(n:usize)->Result<String,String>{
    let mut b=vec![0u8;n];SystemRandom::new().fill(&mut b).map_err(|_|"Không tạo được mã ngẫu nhiên")?;Ok(hex::encode(b))
}
fn valid_hex(v:&str,n:usize)->bool{v.len()==n && v.bytes().all(|b|b.is_ascii_hexdigit())}
fn parse(s:&str,from:SocketAddr)->Option<Found>{
    let ip=match from.ip(){std::net::IpAddr::V4(ip) if ip.is_private()=>ip,_=>return None};
    let p:Vec<_>=s.split(' ').collect();
    if p.len()!=5 || p[0]!="FC_DISCOVERY_3" || !valid_hex(p[2],64) || !matches!(p[3],"0"|"1") || p[4].len()>480{return None}
    let port=p[1].parse::<u16>().ok().filter(|p|*p>0)?;
    let alias=String::from_utf8(hex::decode(p[4]).ok()?).ok()?;
    if alias.is_empty()||alias.chars().any(|c|c.is_control()){return None}
    Some(Found{alias,pin:p[2].to_ascii_lowercase(),address:format!("{ip}:{port}"),paired:p[3]=="1"})
}
pub fn discover()->Result<Vec<Found>,String>{
    let socket=UdpSocket::bind((Ipv4Addr::UNSPECIFIED,0)).map_err(|_|"Không mở được tìm kiếm LAN")?;
    socket.set_broadcast(true).map_err(|_|"Không bật được broadcast")?;
    socket.set_read_timeout(Some(Duration::from_millis(250))).map_err(|_|"Lỗi LAN")?;
    socket.send_to(b"FC_FIND_3",(Ipv4Addr::BROADCAST,PORT)).map_err(|_|"Không gửi được tìm kiếm LAN")?;
    let until=Instant::now()+Duration::from_millis(1100);
    let mut result:Vec<Found>=Vec::new();let mut buf=[0u8;768];
    while Instant::now()<until && result.len()<64{
        if let Ok((n,from))=socket.recv_from(&mut buf){
            if let Ok(s)=std::str::from_utf8(&buf[..n]){if let Some(f)=parse(s,from){
                if !result.iter().any(|x|x.pin==f.pin){result.push(f);}
            }}
        }
    }
    Ok(result)
}
pub fn comparison(pin:&str,nonce:&str)->String{
    let h=hex::encode(Sha256::digest(format!("FC_PAIR_3:{pin}:{nonce}").as_bytes()));
    h[..12].to_ascii_uppercase()
}
pub fn pair(f:&Found,nonce:&str)->Result<String,String>{
    let r=lan::exchange(&f.address,&f.pin,&format!("FCP {nonce}\n"),55)?;
    let token=r.strip_prefix("PAIRED ").filter(|x|valid_hex(x,64)).ok_or("APK không chấp nhận ghép nối")?;
    protect(token)
}
pub fn send(f:&Found,protected:&str,command:&str)->Result<(),String>{
    let token=unprotect(protected)?;
    if !valid_hex(&token,64){return Err("Khóa ghép nối không hợp lệ".into())}
    let r=lan::exchange(&f.address,&f.pin,&format!("FCA {token} {command}\n"),5)?;
    if r=="OK"{Ok(())}else{Err("APK từ chối hoặc đã thu hồi ghép nối".into())}
}

#[derive(Clone,Default,Serialize,Deserialize)]
pub struct ParentPin {pub salt:String,pub hash:String}
impl ParentPin{
    pub fn configured(&self)->bool{!self.hash.is_empty()}
    pub fn set(&mut self,pin:&str)->Result<(),String>{
        if !(6..=12).contains(&pin.len())||!pin.bytes().all(|x|x.is_ascii_digit()){return Err("PIN cần 6–12 chữ số".into())}
        let salt=hex::decode(random_hex(16)?).map_err(|_|"Lỗi mã hóa")?;let mut hash=[0u8;32];
        pbkdf2::derive(pbkdf2::PBKDF2_HMAC_SHA256,NonZeroU32::new(120000).unwrap(),&salt,pin.as_bytes(),&mut hash);
        self.salt=hex::encode(salt);self.hash=hex::encode(hash);Ok(())
    }
    pub fn verify(&self,pin:&str)->bool{
        if !(6..=12).contains(&pin.len())||!pin.bytes().all(|x|x.is_ascii_digit()){return false}
        if let (Ok(salt),Ok(hash))=(hex::decode(&self.salt),hex::decode(&self.hash)){
            if salt.len()!=16||hash.len()!=32{return false}
            pbkdf2::verify(pbkdf2::PBKDF2_HMAC_SHA256,NonZeroU32::new(120000).unwrap(),&salt,pin.as_bytes(),&hash).is_ok()
        }else{false}
    }
}
// DPAPI binds the stored pairing credential to the current Windows user.
#[cfg(windows)]
fn crypt(data:&[u8],encrypt:bool)->Result<Vec<u8>,String>{
    use std::{ffi::c_void,ptr};
    #[repr(C)] struct Blob{len:u32,data:*mut u8}
    #[link(name="crypt32")] extern "system"{
        fn CryptProtectData(input:*const Blob,description:*const u16,entropy:*const Blob,reserved:*mut c_void,prompt:*mut c_void,flags:u32,output:*mut Blob)->i32;
        fn CryptUnprotectData(input:*const Blob,description:*mut *mut u16,entropy:*const Blob,reserved:*mut c_void,prompt:*mut c_void,flags:u32,output:*mut Blob)->i32;
    }
    #[link(name="kernel32")] extern "system"{fn LocalFree(mem:*mut c_void)->*mut c_void;}
    let input=Blob{len:data.len() as u32,data:data.as_ptr() as *mut u8};
    let mut out=Blob{len:0,data:ptr::null_mut()};
    unsafe{
        let ok=if encrypt{CryptProtectData(&input,ptr::null(),ptr::null(),ptr::null_mut(),ptr::null_mut(),1,&mut out)}
        else{CryptUnprotectData(&input,ptr::null_mut(),ptr::null(),ptr::null_mut(),ptr::null_mut(),1,&mut out)};
        if ok==0||out.data.is_null(){return Err("Windows không mở được khóa ghép nối".into())}
        let v=std::slice::from_raw_parts(out.data,out.len as usize).to_vec();
        std::ptr::write_bytes(out.data,0,out.len as usize);LocalFree(out.data as *mut c_void);Ok(v)
    }
}
#[cfg(not(windows))]
fn crypt(_: &[u8],_:bool)->Result<Vec<u8>,String>{Err("Lưu khóa chỉ hỗ trợ Windows".into())}
fn protect(s:&str)->Result<String,String>{crypt(s.as_bytes(),true).map(hex::encode)}
fn unprotect(s:&str)->Result<String,String>{let b=hex::decode(s).map_err(|_|"Khóa lưu không hợp lệ")?;String::from_utf8(crypt(&b,false)?).map_err(|_|"Khóa lưu không hợp lệ".into())}

#[cfg(test)] mod tests{
use super::*;
#[test] fn discovery_rejects_invalid(){let ip="192.168.1.2:45872".parse().unwrap();let s=format!("FC_DISCOVERY_3 1234 {} 0 546162","ab".repeat(32));assert_eq!(parse(&s,ip).unwrap().alias,"Tab");assert!(parse(&s,"8.8.8.8:1".parse().unwrap()).is_none());assert!(parse("bad",ip).is_none());}
#[test] fn compare_changes(){assert_ne!(comparison("a","b"),comparison("a","c"));assert_eq!(comparison("a","b").len(),12);}
#[test] fn pin_validation(){let mut p=ParentPin::default();assert!(p.set("123").is_err());p.set("123456").unwrap();assert!(p.verify("123456"));assert!(!p.verify("123457"));}
}
