#!/usr/bin/env python3
"""Vecteurs de test du 68020 pour Cpu68000 (modèle MC68020), produits par Unicorn (QEMU, M68020).

Outil de développement : il n'est pas lancé par la construction. Les vecteurs qu'il écrit dans
src/test/resources/m68020/ sont rejoués par Cpu68020VectorsTest.

    pip install unicorn            # 2.1.x
    python tools/m68020_vectors.py [graine]

Chaque ligne : nom | état initial (D0-D7 A0-A7 SR) | mots de code | état final (D0-D7 A0-A7 SR PC)
| écritures (adresse:octet final). La mémoire initiale n'est pas stockée : la fenêtre de données
est remplie par une formule que le test reproduit (voir fill), le reste est nul, la table des
vecteurs pointe partout sur HANDLER.
"""
import random, sys, os
from unicorn import Uc, UC_ARCH_M68K, UC_MODE_BIG_ENDIAN, UC_HOOK_MEM_WRITE, UC_HOOK_CODE, UcError
from unicorn import m68k_const as K

CODE, HANDLER, WIN, WIN_END = 0x400, 0x300, 0x1000, 0x11000
CCR_AT = 0x0F00
R_D = [getattr(K, f'UC_M68K_REG_D{i}') for i in range(8)]
R_A = [getattr(K, f'UC_M68K_REG_A{i}') for i in range(8)]

def fill(addr):
    return ((addr * 2654435761) & 0xFFFFFFFF) >> 13 & 0xFF

def window():
    return bytes(fill(a) for a in range(WIN, WIN_END))

WINDOW = window()

def machine(dregs, aregs, sr, words, ccr_at_pc=None):
    uc = Uc(UC_ARCH_M68K, UC_MODE_BIG_ENDIAN)
    uc.ctl_set_cpu_model(K.UC_CPU_M68K_M68020)
    uc.mem_map(0, 1 << 24)
    uc.mem_write(0, b''.join(HANDLER.to_bytes(4, 'big') for _ in range(256)))
    uc.mem_write(HANDLER, b'\x4e\x71')
    uc.mem_write(WIN, WINDOW)
    if ccr_at_pc is not None:
        uc.mem_write(ccr_at_pc, b'\x42\xf8' + CCR_AT.to_bytes(2, 'big'))
    uc.mem_write(CODE, b''.join(w.to_bytes(2, 'big') for w in words))
    uc.reg_write(K.UC_M68K_REG_SR, sr)
    for i in range(8):
        uc.reg_write(R_D[i], dregs[i])
    for i in range(8):
        uc.reg_write(R_A[i], aregs[i])
    uc.reg_write(K.UC_M68K_REG_PC, CODE)
    return uc

def state_of(uc):
    return ([uc.reg_read(r) & 0xFFFFFFFF for r in R_D], [uc.reg_read(r) & 0xFFFFFFFF for r in R_A],
            uc.reg_read(K.UC_M68K_REG_SR) & 0xFFFF, uc.reg_read(K.UC_M68K_REG_PC) & 0xFFFFFF)

def run(dregs, aregs, sr, words):
    """Une instruction. QEMU calcule les indicateurs à la demande et SR lu de l'extérieur peut être
    périmé : une seconde passe exécute MOVE CCR,(CCR_AT).W, posé au PC atteint, dans la foulée."""
    uc = machine(dregs, aregs, sr, words)
    writes = set()
    uc.hook_add(UC_HOOK_MEM_WRITE, lambda u, acc, addr, size, val, ud: writes.update(range(addr, addr + size)))
    try:
        uc.emu_start(CODE, 0xFFFFFF, count=1)
    except (UcError, OSError):
        return None   # instruction refusée par Unicorn, ou plantage du moteur : cas écarté
    od, oa, sr1, pc = state_of(uc)
    mem = {a & 0xFFFFFF: uc.mem_read(a & 0xFFFFFF, 1)[0] for a in writes}
    if pc & 1 or abs(pc - CCR_AT) < 4 or (CODE - 4 <= pc < CODE + 2 * len(words) and pc != CODE):
        return None
    uc2 = machine(dregs, aregs, sr, words, pc)
    seen = []
    uc2.hook_add(UC_HOOK_CODE, lambda u, addr, size, ud: seen.append(addr))
    try:
        uc2.emu_start(CODE, 0xFFFFFF, count=2)
    except (UcError, OSError):
        return None
    od2, oa2, _, _ = state_of(uc2)
    if od2 != od or oa2 != oa or len(seen) != 2 or seen[1] != pc:
        return None
    ccr = int.from_bytes(uc2.mem_read(CCR_AT, 2), 'big') & 0x1F
    return od, oa, (sr1 & 0xFFE0) | ccr, pc, mem

rng = random.Random(int(sys.argv[1]) if len(sys.argv) > 1 else 20261223)

def rdata():
    c = rng.random()
    if c < 0.15: return rng.choice([0, 1, 0xFFFFFFFF, 0x80000000, 0x7FFFFFFF, 0xFFFF, 0x8000, 0x7F, 0x80])
    if c < 0.4: return rng.randrange(0, 0x100)
    if c < 0.55: return rng.randrange(0, 0x10000) | (rng.choice([0, 0xFFFF0000]))
    return rng.getrandbits(32)

def raddr():
    return WIN + 0x1000 + rng.randrange(0, 0xE000) & ~(0 if rng.random() < 0.2 else 1)

def state():
    dregs = [rdata() for _ in range(8)]
    aregs = [raddr() for _ in range(7)] + [0xC000 + 2 * rng.randrange(0, 0x800)]
    sr = 0x2700 | rng.randrange(0, 32)
    return dregs, aregs, sr

def ext_brief():
    return rng.getrandbits(16) & ~0x0100

def ext_full():
    """Mot d'extension complet valide, suivi de ses déplacements."""
    while True:
        e = rng.getrandbits(16) | 0x0100
        e &= ~0x0008
        bds = (e >> 4) & 3
        iis = e & 7
        if bds == 0: continue
        if iis == 4: continue
        if (e & 0x40) and iis > 3: continue
        break
    words = [e]
    bds = (e >> 4) & 3
    small = lambda: rng.randrange(-0x400, 0x400) & 0xFFFF
    if bds == 2: words.append(small())
    if bds == 3:
        v = (rng.randrange(0, 0x400) if rng.random() < 0.5 else WIN + rng.randrange(0, 0xF000)) & 0xFFFFFFFF
        words += [v >> 16, v & 0xFFFF]
    if iis & 3 == 2: words.append(small())
    if iis & 3 == 3:
        v = rng.randrange(-0x400, 0x400) & 0xFFFFFFFF
        words += [v >> 16, v & 0xFFFF]
    return words

def ea_words(mode, reg):
    if mode == 5 or (mode == 7 and reg == 2): return [rng.randrange(-0x400, 0x400) & 0xFFFF]
    if mode == 6 or (mode == 7 and reg == 3): return [ext_brief()] if rng.random() < 0.4 else ext_full()
    if mode == 7 and reg == 0: return [WIN + rng.randrange(0, 0x7000)]
    if mode == 7 and reg == 1: v = WIN + rng.randrange(0, 0xF000); return [v >> 16, v & 0xFFFF]
    return []

def rand_ea(modes):
    mode, reg = rng.choice(modes)
    if reg is None: reg = rng.randrange(8)
    return mode, reg, ea_words(mode, reg)

MEM = [(2, None), (3, None), (4, None), (5, None), (6, None), (7, 0), (7, 1)]
CTRL = [(2, None), (5, None), (6, None), (7, 0), (7, 1), (7, 2), (7, 3)]
INDEXED = [(6, None), (7, 3)]

def fam_indexed():
    mode, reg, w = rand_ea(INDEXED)
    kind = rng.choice(['lea', 'load', 'store'])
    sz = rng.choice([(1, 0x1000), (3, 0x3000), (2, 0x2000)])[1]
    dn = rng.randrange(8)
    if kind == 'lea': return [0x41C0 | (rng.randrange(8) << 9) | (mode << 3) | reg] + w
    if kind == 'load': return [sz | (dn << 9) | (mode << 3) | reg] + w
    if mode == 7: return None
    return [sz | (mode << 6) | (reg << 9) | dn] + w   # MOVE Dn,<ea>

def fam_mull():
    mode, reg, w = rand_ea([(0, None)] * 4 + MEM)
    e = (rng.randrange(8) << 12) | rng.choice([0, 0x800]) | rng.choice([0, 0x400]) | rng.randrange(8)
    return [0x4C00 | (mode << 3) | reg, e] + w

def fam_divl():
    mode, reg, w = rand_ea([(0, None)] * 4 + MEM)
    e = (rng.randrange(8) << 12) | rng.choice([0, 0x800]) | rng.choice([0, 0x400]) | rng.randrange(8)
    return [0x4C40 | (mode << 3) | reg, e] + w

def fam_extb():
    return [0x49C0 | rng.randrange(8)]

def fam_bitfield():
    t = rng.randrange(8)
    readonly = t in (0, 1, 3, 5)
    mode, reg, w = rand_ea([(0, None)] * 3 + [(2, None), (5, None), (7, 0)] + ([(7, 2)] if readonly else []))
    e = (rng.randrange(8) << 12) | rng.getrandbits(12)
    return [0xE8C0 | (t << 8) | (mode << 3) | reg, e] + w

def fam_branch():
    cc = rng.randrange(16)
    disp = rng.randrange(-0x300, 0x3000) & ~1
    v = disp & 0xFFFFFFFF
    return [0x6000 | (cc << 8) | 0xFF, v >> 16, v & 0xFFFF]

def fam_chk2():
    size = rng.randrange(3)
    # CHK2.B (An) : le QEMU d'Unicorn 2.1 met An à zéro (bogue) ; cette forme est écartée
    mode, reg, w = rand_ea([(5, None), (7, 0)] + ([(2, None)] if size else []))
    e = (rng.randrange(16) << 12) | rng.choice([0, 0x800])
    return [0x00C0 | (size << 9) | (mode << 3) | reg, e] + w

def fam_cas():
    size = rng.randrange(1, 4)
    # (A7)+ et -(A7) en octet : le QEMU d'Unicorn 2.1 avance A7 d'un octet au lieu de deux
    mode, reg, w = rand_ea([(2, None), (3, None), (4, None), (5, None), (7, 0)])
    if mode in (3, 4) and reg == 7:
        return None
    e = (rng.randrange(8) << 6) | rng.randrange(8)
    return [0x08C0 | (size << 9) | (mode << 3) | reg, e] + w

def fam_pack():
    base = rng.choice([0x8140, 0x8180])
    return [base | (rng.randrange(8) << 9) | rng.choice([0, 8]) | rng.randrange(8), rng.getrandbits(16)]

def fam_misc():
    # TRAPcc, PACK et UNPK manquent au QEMU d'Unicorn 2.1 (il décode TRAPcc en Scc) : testés à part
    k = rng.choice(['rtd', 'linkl', 'tsta', 'cmpipc', 'mfccr', 'chkl', 'trap', 'div0'])
    if k == 'rtd': return [0x4E74, rng.randrange(-0x40, 0x40) & 0xFFFF]
    if k == 'linkl': v = rng.randrange(-0x100, 0x100) & 0xFFFFFFFF; return [0x4808 | rng.randrange(7), v >> 16, v & 0xFFFF]   # LINK A7 : cas pathologique écarté
    if k == 'tsta': return [0x4A00 | rng.choice([1, 2]) << 6 | 8 | rng.randrange(8)]
    if k == 'cmpipc':
        sz = rng.randrange(3)
        imm = [rng.getrandbits(16)] if sz < 2 else [rng.getrandbits(16), rng.getrandbits(16)]
        if sz == 0: imm = [imm[0] & 0xFF]
        # assez loin du code : la seconde passe pose MOVE CCR juste après l'instruction
        return [0x0C00 | (sz << 6) | 0x3A] + imm + [rng.randrange(0x20, 0x100) & ~1]
    if k == 'mfccr':
        mode, reg, w = rand_ea([(0, None), (2, None), (5, None)])
        return [0x42C0 | (mode << 3) | reg] + w
    if k == 'trapcc':
        r = rng.choice([2, 3, 4])
        return [0x50F8 | (rng.randrange(16) << 8) | r] + [rng.getrandbits(16)] * {2: 1, 3: 2, 4: 0}[r]
    if k == 'chkl':
        mode, reg, w = rand_ea([(0, None), (2, None)])
        return [0x4100 | (rng.randrange(8) << 9) | (mode << 3) | reg] + w
    if k == 'trap': return [0x4E40 | rng.randrange(16)]
    return [0x4C40 | 0x3C, (rng.randrange(8) << 12) | rng.choice([0, 0x800]) | rng.randrange(8), 0, 0]  # DIVx.L #0

FAMILIES = {'indexed': fam_indexed, 'mull': fam_mull, 'divl': fam_divl, 'extb': fam_extb,
            'bitfield': fam_bitfield, 'branchl': fam_branch, 'chk2': fam_chk2, 'cas': fam_cas,
            'misc': fam_misc}

def hx(v, n=8): return format(v, f'0{n}X')

def main():
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'test', 'resources', 'm68020')
    os.makedirs(out, exist_ok=True)
    for name, fam in FAMILIES.items():
        lines, tries = [], 0
        while len(lines) < 300 and tries < 5000:
            tries += 1
            words = fam()
            if not words: continue
            dregs, aregs, sr = state()
            r = run(dregs, aregs, sr, words)
            if r is None: continue
            od, oa, sr2, pc, mem = r
            init = ' '.join(hx(v) for v in dregs + aregs) + ' ' + hx(sr, 4)
            fin = ' '.join(hx(v) for v in od + oa) + ' ' + hx(sr2, 4) + ' ' + hx(pc, 6)
            code = ' '.join(hx(w, 4) for w in words)
            wr = ' '.join(f'{hx(a, 6)}:{hx(b, 2)}' for a, b in sorted(mem.items()))
            lines.append(f'{name}|{init}|{code}|{fin}|{wr}')
        with open(os.path.join(out, name + '.txt'), 'w', newline='\n') as f:
            f.write('\n'.join(lines) + '\n')
        print(name, len(lines), 'vecteurs')

if __name__ == '__main__':
    main()
