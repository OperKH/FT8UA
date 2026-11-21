import sys
def ld(p):
    d={}
    for l in open(p,encoding='utf-8',errors='replace'):
        x=l.rstrip('\n').split('|')
        if len(x)>=2: d[(x[0],' '.join(x[1].split()))]=x
    return d
A=ld(sys.argv[1]); B=ld(sys.argv[2])
print("base",len(A),"new",len(B),"lost",sum(k not in B for k in A),"gain",sum(k not in A for k in B))
for k in A:
    if k not in B: print("  LOST",A[k])
for k in B:
    if k not in A: print("  NEW ",B[k])
