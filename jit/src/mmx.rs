//! MMX (64-bit `mm0..mm7`) helper ops for x86-64 guest code (e.g. Unity embedded libvpx/VP8).

use crate::cpu::*;
use std::cell::RefCell;

thread_local! {
    static MMX_REGS: RefCell<[u64; 8]> = const { RefCell::new([0u64; 8]) };
}

pub const MMX_EMMS: u32 = 0;
pub const MMX_MOVD_TO_MM: u32 = 1;
pub const MMX_MOVD_FROM_MM: u32 = 2;
pub const MMX_MOVQ_LOAD: u32 = 3;
pub const MMX_MOVQ_STORE: u32 = 4;
pub const MMX_PADDB: u32 = 5;
pub const MMX_PADDW: u32 = 6;
pub const MMX_PADDD: u32 = 7;
pub const MMX_PADDQ: u32 = 8;
pub const MMX_PADDSB: u32 = 9;
pub const MMX_PADDSW: u32 = 10;
pub const MMX_PADDUSB: u32 = 11;
pub const MMX_PADDUSW: u32 = 12;
pub const MMX_PSUBB: u32 = 13;
pub const MMX_PSUBW: u32 = 14;
pub const MMX_PSUBD: u32 = 15;
pub const MMX_PSUBQ: u32 = 16;
pub const MMX_PSUBSB: u32 = 17;
pub const MMX_PSUBSW: u32 = 18;
pub const MMX_PSUBUSB: u32 = 19;
pub const MMX_PSUBUSW: u32 = 20;
pub const MMX_PMULLW: u32 = 21;
pub const MMX_PMULHW: u32 = 22;
pub const MMX_PMULHUW: u32 = 23;
pub const MMX_PMULUDQ: u32 = 24;
pub const MMX_PMADDWD: u32 = 25;
pub const MMX_PAND: u32 = 26;
pub const MMX_PANDN: u32 = 27;
pub const MMX_POR: u32 = 28;
pub const MMX_PXOR: u32 = 29;
pub const MMX_PSLLW: u32 = 30;
pub const MMX_PSLLD: u32 = 31;
pub const MMX_PSLLQ: u32 = 32;
pub const MMX_PSRLW: u32 = 33;
pub const MMX_PSRLD: u32 = 34;
pub const MMX_PSRLQ: u32 = 35;
pub const MMX_PSRAW: u32 = 36;
pub const MMX_PSRAD: u32 = 37;
pub const MMX_PCMPEQB: u32 = 38;
pub const MMX_PCMPEQW: u32 = 39;
pub const MMX_PCMPEQD: u32 = 40;
pub const MMX_PCMPGTB: u32 = 41;
pub const MMX_PCMPGTW: u32 = 42;
pub const MMX_PCMPGTD: u32 = 43;
pub const MMX_PUNPCKLBW: u32 = 44;
pub const MMX_PUNPCKHBW: u32 = 45;
pub const MMX_PUNPCKLWD: u32 = 46;
pub const MMX_PUNPCKHWD: u32 = 47;
pub const MMX_PUNPCKLDQ: u32 = 48;
pub const MMX_PUNPCKHDQ: u32 = 49;
pub const MMX_PACKSSWB: u32 = 50;
pub const MMX_PACKSSDW: u32 = 51;
pub const MMX_PACKUSWB: u32 = 52;
pub const MMX_PSHUFW: u32 = 53;
pub const MMX_PAVGB: u32 = 54;
pub const MMX_PAVGW: u32 = 55;
pub const MMX_PMINSW: u32 = 56;
pub const MMX_PMAXSW: u32 = 57;
pub const MMX_PMINUB: u32 = 58;
pub const MMX_PMAXUB: u32 = 59;
pub const MMX_PMOVMSKB: u32 = 60;
pub const MMX_PINSRW: u32 = 61;
pub const MMX_PEXTRW: u32 = 62;
pub const MMX_PSADBW: u32 = 63;
pub const MMX_MASKMOVQ: u32 = 64;
pub const MMX_MOVDQ2Q: u32 = 65;
pub const MMX_MOVQ2DQ: u32 = 66;
pub const MMX_CVTPI2PS: u32 = 67;
pub const MMX_CVTPS2PI: u32 = 68;
pub const MMX_CVTTPS2PI: u32 = 69;
pub const MMX_MOVQ_FROM_GPR: u32 = 70;
pub const MMX_MOVQ_TO_GPR: u32 = 71;

pub const fn pack_mmx(op: u32, dst: u32, src: u32, src_is_mem: bool, src_is_imm: bool, imm: u8) -> u32 {
    (op & 0xFF)
        | ((dst & 0xF) << 8)
        | ((src & 0xF) << 12)
        | ((src_is_mem as u32) << 16)
        | ((src_is_imm as u32) << 17)
        | ((imm as u32) << 24)
}

#[inline]
fn sat_i8(v: i32) -> i8 {
    v.clamp(i8::MIN as i32, i8::MAX as i32) as i8
}
#[inline]
fn sat_u8(v: i32) -> u8 {
    v.clamp(0, 255) as u8
}
#[inline]
fn sat_i16(v: i32) -> i16 {
    v.clamp(i16::MIN as i32, i16::MAX as i32) as i16
}

#[inline]
unsafe fn rd16(addr: u64) -> u16 {
    core::ptr::read_unaligned(addr as *const u16)
}
#[inline]
unsafe fn rd32(addr: u64) -> u32 {
    core::ptr::read_unaligned(addr as *const u32)
}
#[inline]
unsafe fn rd64(addr: u64) -> u64 {
    core::ptr::read_unaligned(addr as *const u64)
}
#[inline]
unsafe fn wr8(addr: u64, v: u8) {
    core::ptr::write_unaligned(addr as *mut u8, v);
}
#[inline]
unsafe fn wr32(addr: u64, v: u32) {
    core::ptr::write_unaligned(addr as *mut u32, v);
}
#[inline]
unsafe fn wr64(addr: u64, v: u64) {
    core::ptr::write_unaligned(addr as *mut u64, v);
}

#[no_mangle]
pub unsafe extern "C" fn se_jit_mmx_op(c: *mut SeCpu, tag: u32, ea: u64, _id: i32) -> i32 {
    let cpu = &mut *c;
    let op = tag & 0xFF;
    let dst = ((tag >> 8) & 0xF) as usize;
    let src = ((tag >> 12) & 0xF) as usize;
    let src_is_mem = ((tag >> 16) & 1) != 0;
    let src_is_imm = ((tag >> 17) & 1) != 0;
    let imm = ((tag >> 24) & 0xFF) as u8;

    MMX_REGS.with(|cell| {
        let mut mm = cell.borrow_mut();

        let rhs: u64 = if src_is_mem {
            if matches!(op, MMX_MOVD_TO_MM | MMX_MOVD_FROM_MM | MMX_PINSRW | MMX_CVTPS2PI | MMX_CVTTPS2PI) {
                0
            } else {
                rd64(ea)
            }
        } else if src_is_imm {
            imm as u64
        } else if src < 8 {
            mm[src]
        } else {
            0
        };
        let lhs: u64 = if dst < 8 { mm[dst] } else { 0 };

        match op {
            MMX_EMMS => {}
            MMX_MOVD_TO_MM => {
                let v = if src_is_mem { rd32(ea) } else { cpu.r[src] as u32 };
                mm[dst & 7] = v as u64;
            }
            MMX_MOVD_FROM_MM => {
                let v = mm[src & 7] as u32;
                if src_is_mem {
                    wr32(ea, v);
                } else {
                    cpu.r[dst] = v as u64;
                }
            }
            MMX_MOVQ_FROM_GPR => {
                mm[dst & 7] = cpu.r[src];
            }
            MMX_MOVQ_TO_GPR => {
                cpu.r[dst] = mm[src & 7];
            }
            MMX_MOVQ_LOAD => {
                mm[dst & 7] = rhs;
            }
            MMX_MOVQ_STORE => {
                wr64(ea, mm[src & 7]);
            }
            MMX_MOVDQ2Q => {
                mm[dst & 7] = u64::from_le_bytes(cpu.xmm[src][0..8].try_into().unwrap());
            }
            MMX_MOVQ2DQ => {
                cpu.xmm[dst][0..8].copy_from_slice(&mm[src & 7].to_le_bytes());
                cpu.xmm[dst][8..16].fill(0);
            }
            MMX_PAND => mm[dst & 7] = lhs & rhs,
            MMX_PANDN => mm[dst & 7] = (!lhs) & rhs,
            MMX_POR => mm[dst & 7] = lhs | rhs,
            MMX_PXOR => mm[dst & 7] = lhs ^ rhs,
            MMX_PADDQ => mm[dst & 7] = lhs.wrapping_add(rhs),
            MMX_PSUBQ => mm[dst & 7] = lhs.wrapping_sub(rhs),
            MMX_PADDB | MMX_PSUBB | MMX_PADDSB | MMX_PSUBSB | MMX_PADDUSB | MMX_PSUBUSB
            | MMX_PCMPEQB | MMX_PCMPGTB | MMX_PAVGB | MMX_PMINUB | MMX_PMAXUB => {
                let a = lhs.to_le_bytes();
                let b = rhs.to_le_bytes();
                let mut out = [0u8; 8];
                for i in 0..8 {
                    out[i] = match op {
                        MMX_PADDB => a[i].wrapping_add(b[i]),
                        MMX_PSUBB => a[i].wrapping_sub(b[i]),
                        MMX_PADDSB => sat_i8((a[i] as i8 as i32) + (b[i] as i8 as i32)) as u8,
                        MMX_PSUBSB => sat_i8((a[i] as i8 as i32) - (b[i] as i8 as i32)) as u8,
                        MMX_PADDUSB => a[i].saturating_add(b[i]),
                        MMX_PSUBUSB => a[i].saturating_sub(b[i]),
                        MMX_PCMPEQB => if a[i] == b[i] { 0xFF } else { 0 },
                        MMX_PCMPGTB => if (a[i] as i8) > (b[i] as i8) { 0xFF } else { 0 },
                        MMX_PAVGB => (((a[i] as u16) + (b[i] as u16) + 1) >> 1) as u8,
                        MMX_PMINUB => a[i].min(b[i]),
                        _ => a[i].max(b[i]),
                    };
                }
                mm[dst & 7] = u64::from_le_bytes(out);
            }
            MMX_PADDW | MMX_PSUBW | MMX_PADDSW | MMX_PSUBSW | MMX_PADDUSW | MMX_PSUBUSW
            | MMX_PMULLW | MMX_PMULHW | MMX_PMULHUW | MMX_PCMPEQW | MMX_PCMPGTW | MMX_PAVGW
            | MMX_PMINSW | MMX_PMAXSW => {
                let mut out = [0u8; 8];
                for i in 0..4 {
                    let a = ((lhs >> (i * 16)) & 0xFFFF) as u16;
                    let b = ((rhs >> (i * 16)) & 0xFFFF) as u16;
                    let r: u16 = match op {
                        MMX_PADDW => a.wrapping_add(b),
                        MMX_PSUBW => a.wrapping_sub(b),
                        MMX_PADDSW => sat_i16((a as i16 as i32) + (b as i16 as i32)) as u16,
                        MMX_PSUBSW => sat_i16((a as i16 as i32) - (b as i16 as i32)) as u16,
                        MMX_PADDUSW => a.saturating_add(b),
                        MMX_PSUBUSW => a.saturating_sub(b),
                        MMX_PMULLW => a.wrapping_mul(b),
                        MMX_PMULHW => (((a as i16 as i32) * (b as i16 as i32)) >> 16) as u16,
                        MMX_PMULHUW => (((a as u32) * (b as u32)) >> 16) as u16,
                        MMX_PCMPEQW => if a == b { 0xFFFF } else { 0 },
                        MMX_PCMPGTW => if (a as i16) > (b as i16) { 0xFFFF } else { 0 },
                        MMX_PAVGW => (((a as u32) + (b as u32) + 1) >> 1) as u16,
                        MMX_PMINSW => (a as i16).min(b as i16) as u16,
                        _ => (a as i16).max(b as i16) as u16,
                    };
                    out[i * 2..i * 2 + 2].copy_from_slice(&r.to_le_bytes());
                }
                mm[dst & 7] = u64::from_le_bytes(out);
            }
            MMX_PADDD | MMX_PSUBD | MMX_PCMPEQD | MMX_PCMPGTD => {
                let mut out = [0u8; 8];
                for i in 0..2 {
                    let a = ((lhs >> (i * 32)) & 0xFFFF_FFFF) as u32;
                    let b = ((rhs >> (i * 32)) & 0xFFFF_FFFF) as u32;
                    let r = match op {
                        MMX_PADDD => a.wrapping_add(b),
                        MMX_PSUBD => a.wrapping_sub(b),
                        MMX_PCMPEQD => if a == b { 0xFFFF_FFFF } else { 0 },
                        _ => if (a as i32) > (b as i32) { 0xFFFF_FFFF } else { 0 },
                    };
                    out[i * 4..i * 4 + 4].copy_from_slice(&r.to_le_bytes());
                }
                mm[dst & 7] = u64::from_le_bytes(out);
            }
            MMX_PMULUDQ => {
                mm[dst & 7] = ((lhs as u32) as u64) * ((rhs as u32) as u64);
            }
            MMX_PMADDWD => {
                let a0 = (lhs & 0xFFFF) as i16 as i32;
                let a1 = ((lhs >> 16) & 0xFFFF) as i16 as i32;
                let a2 = ((lhs >> 32) & 0xFFFF) as i16 as i32;
                let a3 = ((lhs >> 48) & 0xFFFF) as i16 as i32;
                let b0 = (rhs & 0xFFFF) as i16 as i32;
                let b1 = ((rhs >> 16) & 0xFFFF) as i16 as i32;
                let b2 = ((rhs >> 32) & 0xFFFF) as i16 as i32;
                let b3 = ((rhs >> 48) & 0xFFFF) as i16 as i32;
                let r0 = a0.wrapping_mul(b0).wrapping_add(a1.wrapping_mul(b1)) as u32;
                let r1 = a2.wrapping_mul(b2).wrapping_add(a3.wrapping_mul(b3)) as u32;
                mm[dst & 7] = (r0 as u64) | ((r1 as u64) << 32);
            }
            MMX_PSLLW | MMX_PSRLW | MMX_PSRAW => {
                let cnt = rhs;
                let mut out = 0u64;
                for i in 0..4 {
                    let a = ((lhs >> (i * 16)) & 0xFFFF) as u16;
                    let r: u16 = match op {
                        MMX_PSLLW => if cnt >= 16 { 0 } else { a << cnt },
                        MMX_PSRLW => if cnt >= 16 { 0 } else { a >> cnt },
                        _ => ((a as i16) >> cnt.min(15)) as u16,
                    };
                    out |= (r as u64) << (i * 16);
                }
                mm[dst & 7] = out;
            }
            MMX_PSLLD | MMX_PSRLD | MMX_PSRAD => {
                let cnt = rhs;
                let mut out = 0u64;
                for i in 0..2 {
                    let a = ((lhs >> (i * 32)) & 0xFFFF_FFFF) as u32;
                    let r: u32 = match op {
                        MMX_PSLLD => if cnt >= 32 { 0 } else { a << cnt },
                        MMX_PSRLD => if cnt >= 32 { 0 } else { a >> cnt },
                        _ => ((a as i32) >> cnt.min(31)) as u32,
                    };
                    out |= (r as u64) << (i * 32);
                }
                mm[dst & 7] = out;
            }
            MMX_PSLLQ => mm[dst & 7] = if rhs >= 64 { 0 } else { lhs << rhs },
            MMX_PSRLQ => mm[dst & 7] = if rhs >= 64 { 0 } else { lhs >> rhs },
            MMX_PUNPCKLBW | MMX_PUNPCKHBW => {
                let a = lhs.to_le_bytes();
                let b = rhs.to_le_bytes();
                let off = if op == MMX_PUNPCKHBW { 4 } else { 0 };
                let mut out = [0u8; 8];
                for i in 0..4 {
                    out[i * 2] = a[off + i];
                    out[i * 2 + 1] = b[off + i];
                }
                mm[dst & 7] = u64::from_le_bytes(out);
            }
            MMX_PUNPCKLWD | MMX_PUNPCKHWD => {
                let off = if op == MMX_PUNPCKHWD { 2 } else { 0 };
                let mut out = 0u64;
                for i in 0..2 {
                    let aw = (lhs >> ((off + i) * 16)) & 0xFFFF;
                    let bw = (rhs >> ((off + i) * 16)) & 0xFFFF;
                    out |= (aw << (i * 32)) | (bw << (i * 32 + 16));
                }
                mm[dst & 7] = out;
            }
            MMX_PUNPCKLDQ => mm[dst & 7] = (lhs & 0xFFFF_FFFF) | ((rhs & 0xFFFF_FFFF) << 32),
            MMX_PUNPCKHDQ => mm[dst & 7] = (lhs >> 32) | (rhs & 0xFFFF_FFFF_0000_0000),
            MMX_PACKSSWB | MMX_PACKUSWB => {
                let mut out = [0u8; 8];
                for i in 0..4 {
                    let a = ((lhs >> (i * 16)) & 0xFFFF) as i16 as i32;
                    let b = ((rhs >> (i * 16)) & 0xFFFF) as i16 as i32;
                    out[i] = if op == MMX_PACKSSWB { sat_i8(a) as u8 } else { sat_u8(a) };
                    out[i + 4] = if op == MMX_PACKSSWB { sat_i8(b) as u8 } else { sat_u8(b) };
                }
                mm[dst & 7] = u64::from_le_bytes(out);
            }
            MMX_PACKSSDW => {
                let mut out = [0u8; 8];
                for i in 0..2 {
                    let a = ((lhs >> (i * 32)) & 0xFFFF_FFFF) as i32;
                    let b = ((rhs >> (i * 32)) & 0xFFFF_FFFF) as i32;
                    out[i * 2..i * 2 + 2].copy_from_slice(&(sat_i16(a) as u16).to_le_bytes());
                    out[(i + 2) * 2..(i + 2) * 2 + 2].copy_from_slice(&(sat_i16(b) as u16).to_le_bytes());
                }
                mm[dst & 7] = u64::from_le_bytes(out);
            }
            MMX_PSHUFW => {
                let mut out = 0u64;
                for i in 0..4 {
                    let sel = ((imm >> (i * 2)) & 3) as usize;
                    let w = (rhs >> (sel * 16)) & 0xFFFF;
                    out |= w << (i * 16);
                }
                mm[dst & 7] = out;
            }
            MMX_PMOVMSKB => {
                let b = mm[src & 7].to_le_bytes();
                let mut m = 0u32;
                for i in 0..8 {
                    if (b[i] & 0x80) != 0 {
                        m |= 1 << i;
                    }
                }
                cpu.r[dst] = m as u64;
            }
            MMX_PINSRW => {
                let w = if src_is_mem { rd16(ea) } else { cpu.r[src] as u16 } as u64;
                let lane = (imm & 3) as usize;
                let mask = !(0xFFFFu64 << (lane * 16));
                mm[dst & 7] = (lhs & mask) | (w << (lane * 16));
            }
            MMX_PEXTRW => {
                let lane = (imm & 3) as usize;
                let w = ((mm[src & 7] >> (lane * 16)) & 0xFFFF) as u32;
                cpu.r[dst] = w as u64;
            }
            MMX_PSADBW => {
                let a = lhs.to_le_bytes();
                let b = rhs.to_le_bytes();
                let mut sum = 0u64;
                for i in 0..8 {
                    sum += a[i].abs_diff(b[i]) as u64;
                }
                mm[dst & 7] = sum;
            }
            MMX_MASKMOVQ => {
                let data = lhs.to_le_bytes();
                let mask = rhs.to_le_bytes();
                let base = cpu.r[7]; // RDI
                for i in 0..8 {
                    if (mask[i] & 0x80) != 0 {
                        wr8(base.wrapping_add(i as u64), data[i]);
                    }
                }
            }
            MMX_CVTPI2PS => {
                let a = (rhs & 0xFFFF_FFFF) as i32 as f32;
                let b = (rhs >> 32) as i32 as f32;
                cpu.xmm[dst][0..4].copy_from_slice(&a.to_le_bytes());
                cpu.xmm[dst][4..8].copy_from_slice(&b.to_le_bytes());
            }
            MMX_CVTPS2PI | MMX_CVTTPS2PI => {
                let (f0, f1) = if src_is_mem {
                    (f32::from_bits(rd32(ea)), f32::from_bits(rd32(ea.wrapping_add(4))))
                } else {
                    (
                        f32::from_le_bytes(cpu.xmm[src][0..4].try_into().unwrap()),
                        f32::from_le_bytes(cpu.xmm[src][4..8].try_into().unwrap()),
                    )
                };
                let cvt = |x: f32| -> i32 {
                    let r = if op == MMX_CVTTPS2PI { x.trunc() } else { x.round_ties_even() };
                    if r.is_nan() || r < -2147483648.0 || r >= 2147483648.0 { i32::MIN } else { r as i32 }
                };
                mm[dst & 7] = ((cvt(f0) as u32) as u64) | (((cvt(f1) as u32) as u64) << 32);
            }
            _ => {}
        }
    });
    SE_OK
}
