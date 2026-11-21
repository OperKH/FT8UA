#!/usr/bin/env python3
"""Паспорт запускача Windows (FT8UA.exe — копія javaw.exe): назва в сповіщеннях, диспетчері задач і властивостях файлу.
Windows підписує сповіщення трея полем FileDescription — у javaw.exe це «OpenJDK Platform binary» (автор 21.11).
Рядки в ресурсі VS_VERSIONINFO переписуються на місці: новий рядок не довший за старий, решта — нулі (рядок закінчується
нулем, розміри ресурсу не змінюються). Код виходу 1 — поле не знайдено.
python3 tools/exe_rename.py <FT8UA.exe> [версія]"""
import sys

FIELDS = {'FileDescription': 'FT8UA', 'ProductName': 'FT8UA', 'CompanyName': 'UARO',
          'InternalName': 'FT8UA', 'OriginalFilename': 'FT8UA.exe'}


def patch(b, key, val):
    k = key.encode('utf-16le') + b'\x00\x00'
    i = b.find(k)
    if i < 0:
        return None
    j = i + len(k)
    while j % 4:  # значення вирівняне на 4 байти
        j += 1
    q = j
    while b[q:q + 2] != b'\x00\x00':
        q += 2
    old = (q - j) // 2
    v = val[:old]
    b[j:q] = (v.encode('utf-16le') + b'\x00\x00' * (old - len(v)))
    return old


def main(a):
    p = a[1]
    b = bytearray(open(p, 'rb').read())
    for k, v in FIELDS.items():
        if patch(b, k, v) is None:
            print('ПОМИЛКА: у %s немає поля %s' % (p, k))
            return 1
    if len(a) > 2:  # версія програми замість версії Java (там, де вміщається)
        for k in ('ProductVersion', 'FileVersion'):
            patch(b, k, a[2])
    open(p, 'wb').write(bytes(b))
    print('Паспорт %s: FT8UA' % p)
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv))
