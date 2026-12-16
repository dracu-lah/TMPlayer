import hashlib,re
def ldkey(s):
    w=re.findall(r'[a-z0-9]+',re.sub(r'\{\w+\}',' ',s).lower())[:4]
    return 'ld.%s_%s'%('_'.join(w) or 'text',hashlib.sha1(s.encode()).hexdigest()[:4])
