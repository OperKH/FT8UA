import random,sys
sys.argv += ['']*3
R = random.Random(int(sys.argv[1] or 5))
N = int(sys.argv[2] or 4000)
L='ABCDEFGHIJKLMNOPQRSTUVWXYZ'; D='0123456789'
def std():
    p = R.choice([R.choice(L), R.choice(L)+R.choice(L), R.choice(L)+R.choice(D), R.choice(D)+R.choice(L)])
    return p + R.choice(D) + ''.join(R.choice(L) for _ in range(R.randint(1,3)))
def call():
    c = std(); r = R.random()
    if r < 0.15: return c + '/P'
    if r < 0.2: return R.choice(['UR5','PJ4','DL','F'])+'/'+c
    return c
SEC="AB AK AL AR AZ BC CO CT DE EB EMA ENY EPA EWA GA GH IA ID IL IN KS KY LA LAX NS MB MDC ME MI MN MO MS MT NC ND NE NFL NH NL NLI NM NNJ NNY TER NTX NV OH OK ONE ONN ONS OR ORG PAC PR QC RI SB SC SCV SD SDG SF SFL SJV SK SNJ STX SV TN UT VA VI VT WCF WI WMA WNY WPA WTX WV WWA WY DX PE NB".split()
ST="AL AK AZ AR CA CO CT DE FL GA NY TX MA WI ON QC BC NB NS DC DR FR X01 X50 X99 PEI NWT".split()
def g4(): return R.choice('ABCDEFGHIJKLMNOPQR')+R.choice('ABCDEFGHIJKLMNOPQR')+R.choice(D)+R.choice(D)
def g6(): return g4()+R.choice('ABCDEFGHIJKLMNOPQRSTUVWX')+R.choice('ABCDEFGHIJKLMNOPQRSTUVWX')
for _ in range(N):
    k = R.random()
    if k < 0.15:
        ntx = R.randint(1, 33); m = '%s %s %s%d%s %s' % (std(), std(), 'R ' if R.random() < .5 else '', ntx, R.choice('ABCDEFGH'), R.choice(SEC))
    elif k < 0.32:
        rst = '5%d9' % R.randint(1, 9)
        ex = R.choice(ST) if R.random() < .5 else '%04d' % R.randint(0, 8500)
        m = '%s%s %s %s%s %s' % ('TU; ' if R.random() < .3 else '', std(), std(), 'R ' if R.random() < .5 else '', rst, ex)
    elif k < 0.45:
        m = '<%s> <%s> %s%d %s' % (call(), call(), 'R ' if R.random() < .5 else '', R.randint(515000, 599999), g6())
    elif k < 0.55:
        m = '%s %s %d' % (std(), g4(), R.randint(0, 70))
    elif k < 0.62:
        m = '%s %d' % (call(), R.randint(0, 99))
    elif k < 0.75:
        m = ''.join(R.choice('0123456789ABCDEF') for _ in range(R.randint(1, 20)))
    elif k < 0.9:
        m = '%s RR73; %s <%s> %+d' % (std(), std(), call(), R.randint(-40, 40))
    else:
        m = 'CQ %s %s %s' % (R.choice(['RU', 'WW', 'FD', 'TEST', 'DX', '000', '999', 'ABCD', 'X']), call(), g4())
    print('M ' + m)
for _ in range(300):
    print('H 0 5|' + ''.join(R.choice('0123456789ABCDEF') for _ in range(R.randint(1, 18))))
for _ in range(300):
    print('H 0 6|<%s> %s' % (call(), g6() if R.random() < .5 else g4()))
