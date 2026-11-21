import random,sys
fixed = """CQ UT3UTX KO50
CQ DX UT3UTX KO50
CQ POTA UT3UTX KO50
CQ TEST K1ABC FN42
CQ 123 K1ABC FN42
CQ EU UT3UTX KO50
CQ NA K1ABC FN42
CQ UR UT3UTX KO50
CQ ABCD K1ABC FN42
CQ UT3UTX
QRZ UT3UTX KO50
DE UT3UTX KO50
UT3UTX K1ABC FN42
K1ABC UT3UTX -12
UT3UTX K1ABC R-05
K1ABC UT3UTX RRR
UT3UTX K1ABC RR73
K1ABC UT3UTX 73
K1ABC UT3UTX +03
K1ABC UT3UTX R+10
K1ABC UT3UTX -30
K1ABC UT3UTX -31
K1ABC UT3UTX -50
K1ABC UT3UTX +49
K1ABC UT3UTX R-24
K1ABC UT3UTX +5
K1ABC UT3UTX R KO50
UT3UTX K1ABC
UT3UTX/P K1ABC FN42
K1ABC UT3UTX/P R-10
W9XYZ/R K1ABC/R R FN42
PA3XYZ/P GM4ABC/P R JO22
<UT3UTX> K1ABC -10
K1ABC <UT3UTX> RR73
CQ PJ4/K1ABC
CQ UR5/UT3UTX
<W9XYZ> PJ4/K1ABC
<W9XYZ> PJ4/K1ABC RR73
PJ4/K1ABC <W9XYZ> RRR
PJ4/K1ABC <W9XYZ> 73
UT3UTX/MM <K1ABC>
<UT3UTX> K1ABC/MM 73
<K1ABC> UT3UTX/QRP RR73
CQ UT3UTX/MM
<UT3UTX> 4U1ITU 73
4U1ITU UT3UTX -07
K1ABC RR73; W9XYZ <KH1/KH7Z> -11
K1ABC RR73; W9XYZ <KH1/KH7Z> +07
UT3UTX RR73; K1ABC <3Y0J> -20
WA9XYZ KA1ABC R 16A EMA
WA9XYZ KA1ABC 32A EMA
K1ABC W9XYZ 6A WI
W9XYZ K1ABC R 2B DX
123456789ABCDEF012
0A1B
FFFFFF
7FFFFF
800000000000000000
DEADBEEF
K1ABC FN42 37
K1ABC FN42 3
PJ4/K1ABC 37
K1ABC/7 30
K1ABC/A12 30
K1ABC W9XYZ 579 WI
W9XYZ K1ABC R 589 MA
TU; KA0DEF K1ABC R 569 MA
K1ABC G3AAA 529 0013
G3AAA K1ABC R 599 0128
<PA3XYZ> <G4ABC/P> R 590003 IO91NP
<G4ABC/P> <PA3XYZ> 570123 IO91NP
TNX 73 GL
HELLO WORLD
73 DE UT3UTX
tnx fer qso
THIS IS A LONG MESSAGE OK
  K1ABC   W9XYZ   FN42
cq ut3utx ko50
CQ
73
RR73
TNX/UR 5NN?
UR+5 -3 /.?
K1ABC W9XYZ R
K1ABC W9XYZ FN42 FN43
K1ABC W9XYZ RR74
QU1RK K1ABC FN42
3DA0XY K1ABC -10
3XA1AB K1ABC -10
UT3UTX K1ABC JJ00
UT3UTX K1ABC RR99
CQ_DX UT3UTX KO50
CQ DX PJ4/K1ABC
UT3UTX K1ABC 579 KO50
K1ABC UT3UTX R+50
EM0U/P UT3UTX -15""".split('\n')
R = random.Random(int(sys.argv[2]) if len(sys.argv) > 2 else 20261110)
NF = int(sys.argv[3]) if len(sys.argv) > 3 else 3000
L='ABCDEFGHIJKLMNOPQRSTUVWXYZ'; D='0123456789'
def std():
    p = R.choice([R.choice(L), R.choice(L)+R.choice(L), R.choice(L)+R.choice(D), R.choice(D)+R.choice(L)])
    return p + R.choice(D) + ''.join(R.choice(L) for _ in range(R.randint(1,3)))
def call():
    r = R.random()
    c = std()
    if r < 0.08: return c + '/P'
    if r < 0.12: return c + '/R'
    if r < 0.18: return R.choice(['UR5','PJ4','VP2E','KH6','DL','F','EA8','OH0'])+'/'+c
    if r < 0.21: return c + '/' + R.choice(['MM','QRP','AM','7','A','P2'])
    return c
def grid(): return R.choice('ABCDEFGHIJKLMNOPQR')+R.choice('ABCDEFGHIJKLMNOPQR')+R.choice(D)+R.choice(D)
def rpt():
    v = R.randint(-30, 20)
    return ('+' if v >= 0 else '-') + '%02d' % abs(v)
out=list(fixed)
for _ in range(NF):
    k = R.random()
    a, b = call(), call()
    if k < 0.15: m = 'CQ %s %s' % (a, grid())
    elif k < 0.22: m = 'CQ %s %s %s' % (R.choice(['DX','POTA','EU','NA','AS','TEST','SOTA','UR','FD','RU']), a, grid())
    elif k < 0.40: m = '%s %s %s' % (a, b, grid())
    elif k < 0.55: m = '%s %s %s' % (a, b, rpt())
    elif k < 0.67: m = '%s %s R%s' % (a, b, rpt())
    elif k < 0.80: m = '%s %s %s' % (a, b, R.choice(['RRR','RR73','73']))
    elif k < 0.86: m = '<%s> %s %s' % (a, b, R.choice(['RRR','RR73','73','']))
    elif k < 0.90: m = '%s <%s> %s' % (a, b, R.choice(['RRR','RR73','73','']))
    elif k < 0.93: m = '%s %s' % (a, b)
    elif k < 0.96: m = '%s RR73; %s <%s> %s' % (std(), std(), call(), rpt())
    else: m = ''.join(R.choice(L+D+' +-./?') for _ in range(R.randint(1,20)))
    out.append(m.strip())
mode = sys.argv[1] if len(sys.argv) > 1 else 'M'
for m in out: print('M ' + m)
for h in ['0 5|123456789ABCDEF012', '0 5|FFF', '0 6|<PJ4/K1ABC> FN42AB', '0 6|<UT3UTX/P> KO50', '0 6|<K1ABC> FN42', '-1 -1|K1ABC FN42 37']:
    print('H ' + h)
for f0, m in [(1500.0, 'CQ UT3UTX KO50'), (600.5, 'K1ABC UT3UTX R-12'), (2850.0, '<W9XYZ> PJ4/K1ABC RR73'), (1234.56, 'TNX 73 GL')]:
    print('W %s|%s' % (f0, m))
