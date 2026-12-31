# Summarise boot.sh's output: unlock time vs. first Displayed / BoldlyBoot marks.
import re,sys,os
out=sys.argv[1]
times=open(os.path.join(out,'times.txt')).read()
print('```'); print(times); print(open(os.path.join(out,'cold.txt')).read()); 
for f in ['wallpaper-set.txt','boldly-fast-wallpaper-locked.txt','boldly-settled-wallpaper-locked.txt','boldly-fast-top-locked.txt']:
    p=os.path.join(out,f)
    if os.path.exists(p): print('--',f); print(open(p).read())
print(open(os.path.join(out,'top.txt')).read() if os.path.exists(os.path.join(out,'top.txt')) else '')
for tag in ['boldly-fast','boldly-settled','stock']:
    p=os.path.join(out,tag+'-key.txt')
    if not os.path.exists(p): continue
    print('==',tag)
    m=re.search(tag+r' unlock at ([\d.]+)',times); t0=float(m.group(1)) if m else 0
    for line in open(p):
        if 'AconfigFlags' in line or 'PackageSettings' in line or 'SystemServerTiming' in line or 'StorageManager' in line: continue
        u=re.match(r'\s*([\d.]+)',line)
        if not u: continue
        print(f"{float(u.group(1))-t0:+8.2f}s  {line.strip()[:220]}")
print('```')
