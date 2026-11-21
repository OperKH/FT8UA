import re,sys
W=sys.argv[1]; out=sys.argv[2]
g=re.findall(r'"([0-9a-f]{23})"',open(W+'/ldpc_174_91_c_generator.f90').read())
assert len(g)==83
t=open(W+'/ldpc_174_91_c_parity.f90').read()
def block(name):
    m=re.search(r'data\s+'+name+r'/(.*?)/',t,re.S)
    return [int(x) for x in re.findall(r'\d+',m.group(1))]
Mn=block('Mn'); Nm=block('Nm'); nrw=block('nrw')
assert len(Mn)==174*3 and len(Nm)==83*7 and len(nrw)==83, (len(Mn),len(Nm),len(nrw))
L=[]
L.append('package ua.ft8ua.core;\n')
L.append('/**\n * Таблиці коду LDPC(174,91) FT8/FT4 — згенеровано з WSJT-X (lib/ft8/ldpc_174_91_c_generator.f90, ldpc_174_91_c_parity.f90;\n * GPLv3, © Joe Taylor K1JT та ін.) скриптом v2/tools/gen_ldpc.py. Не редагувати вручну.\n */')
L.append('public final class Ldpc174 {\n    private Ldpc174() { }\n')
L.append('    public static final int N = 174, K = 91, M = 83;\n')
L.append('    /** Генератор: рядок i (0..82) — 91 біт стовпців 0..90 (1 — біт повідомлення входить у перевірку i). */')
L.append('    public static final String[] GEN_HEX = {')
for i,x in enumerate(g): L.append('            "%s"%s'%(x,',' if i<82 else ''))
L.append('    };\n')
L.append('    /** Mn[bit 0..173] — 3 перевірки (1-базові), як у WSJT-X. */')
L.append('    public static final int[][] MN = {')
rows=['{%d, %d, %d}'%tuple(Mn[3*i:3*i+3]) for i in range(174)]
for i in range(0,174,6): L.append('            '+', '.join(rows[i:i+6])+(',' if i+6<174 else ''))
L.append('    };\n')
L.append('    /** Nm[check 0..82] — до 7 бітів (1-базові, 0 — немає), як у WSJT-X. */')
L.append('    public static final int[][] NM = {')
rows=['{%s}'%', '.join(map(str,Nm[7*i:7*i+7])) for i in range(83)]
for i in range(0,83,3): L.append('            '+', '.join(rows[i:i+3])+(',' if i+3<83 else ''))
L.append('    };\n')
L.append('    public static final int[] NRW = {'+', '.join(map(str,nrw))+'};\n')
L.append('    private static final byte[][] GEN = new byte[M][K];')
L.append('    static {')
L.append('        for (int i = 0; i < M; i++)')
L.append('            for (int j = 0; j < 23; j++) {')
L.append('                int v = Character.digit(GEN_HEX[i].charAt(j), 16), nb = j == 22 ? 3 : 4;')
L.append('                for (int b = 0; b < nb; b++) if (((v >> (3 - b)) & 1) != 0) GEN[i][j * 4 + b] = 1;')
L.append('            }')
L.append('    }\n')
L.append('    /** Біт генератора: перевірка i (0..82), біт повідомлення j (0..90). */')
L.append('    public static int gen(int i, int j) { return GEN[i][j]; }')
L.append('}')
open(out,'w').write('\n'.join(L)+'\n')
print('ok',len(g))
