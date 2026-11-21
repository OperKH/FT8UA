#!/bin/bash
# FT8UA / UARO — базовий захист сервера (Debian/Ubuntu; частково RHEL). Запуск від root: bash harden.sh
# Безпечно для повторного запуску. Перед змінами SSH перевіряє, що вхід за ключем уже налаштовано,
# інакше пароль для root НЕ вимикається (щоб не втратити доступ).
set -u
LOG=/root/ft8ua-harden.log
exec > >(tee -a "$LOG") 2>&1
ok()   { echo "  [OK]  $*"; }
warn() { echo "  [!!]  $*"; }
step() { echo; echo "=== $*"; }
[ "$(id -u)" = 0 ] || { echo "Потрібен root"; exit 1; }
echo "FT8UA harden  $(date -Is)"
TS=$(date +%Y%m%d%H%M%S)
if command -v apt-get >/dev/null; then PM=apt; else PM=other; fi

step "1. Оновлення системи"
if [ $PM = apt ]; then
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -q && apt-get -y -q -o Dpkg::Options::=--force-confold upgrade && ok "пакети оновлено"
  apt-get install -y -q ufw fail2ban unattended-upgrades >/dev/null && ok "ufw, fail2ban, unattended-upgrades встановлено"
  printf 'APT::Periodic::Update-Package-Lists "1";\nAPT::Periodic::Unattended-Upgrade "1";\nAPT::Periodic::AutocleanInterval "7";\n' > /etc/apt/apt.conf.d/20auto-upgrades
  ok "автоматичні оновлення безпеки увімкнено"
else
  (dnf -y upgrade || yum -y update) && ok "пакети оновлено"
  (dnf -y install epel-release fail2ban firewalld dnf-automatic || yum -y install epel-release fail2ban firewalld) >/dev/null 2>&1
  systemctl enable --now dnf-automatic-install.timer >/dev/null 2>&1 && ok "автооновлення (dnf-automatic) увімкнено"
fi

step "2. SSH"
SSHD=/etc/ssh/sshd_config
cp -a $SSHD $SSHD.bak-$TS
KEYS=0; [ -s /root/.ssh/authorized_keys ] && KEYS=$(grep -cE '^(ssh-|ecdsa-)' /root/.ssh/authorized_keys)
# KEEP_PASS=1 — лишити вхід паролем (автор 13.11: не прив'язувати сервер до одного ноута, доки не додано ключ неттопа)
REALKEYS=$KEYS; [ "${KEEP_PASS:-0}" = 1 ] && KEYS=0
mkdir -p /etc/ssh/sshd_config.d
grep -qE '^\s*Include\s+/etc/ssh/sshd_config.d' $SSHD || sed -i '1i Include /etc/ssh/sshd_config.d/*.conf' $SSHD
{
  echo "# FT8UA harden $TS"
  echo "MaxAuthTries 3"
  echo "LoginGraceTime 30"
  echo "MaxStartups 10:30:60"
  echo "X11Forwarding no"
  echo "PermitEmptyPasswords no"
  echo "ClientAliveInterval 300"
  echo "ClientAliveCountMax 2"
  if [ "$KEYS" -gt 0 ]; then
    echo "PermitRootLogin prohibit-password"
    echo "PasswordAuthentication no"
    echo "KbdInteractiveAuthentication no"
  fi
} > /etc/ssh/sshd_config.d/00-ft8ua-harden.conf
# старі «PasswordAuthentication yes» в інших файлах .d, що йдуть раніше за алфавітом, перекрили б наш
for f in /etc/ssh/sshd_config.d/*.conf; do [ "$f" = /etc/ssh/sshd_config.d/00-ft8ua-harden.conf ] && continue; [ "$KEYS" -gt 0 ] && sed -i 's/^\s*PasswordAuthentication\s\+yes/# &  (вимкнено FT8UA harden)/' "$f"; done
if sshd -t; then
  systemctl reload ssh 2>/dev/null || systemctl reload sshd 2>/dev/null || service ssh reload
  if [ "$KEYS" -gt 0 ]; then ok "вхід root лише за ключем ($KEYS ключ.), паролі по SSH вимкнено"
  elif [ "${KEEP_PASS:-0}" = 1 ]; then warn "вхід паролем ЛИШЕНО на прохання (KEEP_PASS=1; ключів: $REALKEYS); підбір паролів блокує fail2ban"
  else warn "ключів у /root/.ssh/authorized_keys немає — вхід за паролем ЛИШЕНО (щоб не втратити доступ). Спершу додайте ключ і запустіть ще раз"; fi
  ok "SSH: MaxAuthTries 3, LoginGraceTime 30, без X11"
else
  warn "конфіг SSH з помилкою — повертаю як було"; rm -f /etc/ssh/sshd_config.d/00-ft8ua-harden.conf; cp -a $SSHD.bak-$TS $SSHD
fi
SSHPORT=$(sshd -T 2>/dev/null | awk '/^port /{print $2; exit}'); SSHPORT=${SSHPORT:-22}

step "3. Брандмауер: відкрито лише потрібне"
echo "  відкриті зараз порти (TCP, назовні):"
ss -ltnH 2>/dev/null | awk '{print $4}' | grep -vE '^(127\.|\[::1\]|::1)' | sed 's/.*://' | sort -un | tr '\n' ' '; echo
OPEN="$SSHPORT 80 443"
for p in $(ss -ltnH 2>/dev/null | awk '{print $4}' | grep -vE '^(127\.|\[::1\]|::1)' | sed 's/.*://' | sort -un); do
  case " $OPEN " in *" $p "*) continue;; esac
  case $p in
    3306|5432|6379|11211|27017|9200|8095) warn "порт $p (база даних/службовий) слухає назовні — НЕ відкриваю в брандмауері";;
    25|465|587|993|995|143|110|53|21) OPEN="$OPEN $p"; echo "  лишаю відкритим порт $p (пошта/DNS/FTP — працював до цього)";;
    *) warn "невідомий відкритий порт $p — НЕ відкриваю; якщо він потрібен: ufw allow $p/tcp";;
  esac
done
if command -v ufw >/dev/null; then
  ufw --force reset >/dev/null
  ufw default deny incoming >/dev/null; ufw default allow outgoing >/dev/null
  for p in $OPEN; do ufw allow $p/tcp >/dev/null; done
  ufw limit $SSHPORT/tcp >/dev/null
  ufw --force enable >/dev/null && ok "ufw увімкнено: відкрито $OPEN (SSH з обмеженням частоти)"
elif command -v firewall-cmd >/dev/null; then
  systemctl enable --now firewalld >/dev/null 2>&1
  for p in $OPEN; do firewall-cmd -q --permanent --add-port=$p/tcp; done
  firewall-cmd -q --reload && ok "firewalld: відкрито $OPEN"
fi

step "4. fail2ban (блок підбору паролів)"
mkdir -p /etc/fail2ban/jail.d
cat > /etc/fail2ban/jail.d/ft8ua.local <<EOF
[DEFAULT]
bantime = 1h
findtime = 10m
maxretry = 5
backend = systemd

[sshd]
# м'яко (автор 13.11): одруківки при вході не страшні — блок лише після 10 невдалих спроб за 10 хв і лише на 30 хв
enabled = true
port = $SSHPORT
maxretry = 10
findtime = 10m
bantime = 30m

[nginx-limit-req]
enabled = true
port = http,https
logpath = /var/log/nginx/error.log
backend = auto
EOF
systemctl enable fail2ban >/dev/null 2>&1; systemctl restart fail2ban && sleep 2
fail2ban-client status 2>/dev/null | grep -q "Jail list" && ok "fail2ban: $(fail2ban-client status | sed -n 's/.*Jail list:\s*//p')" || warn "fail2ban не запустився"

step "5. Ядро (sysctl)"
cat > /etc/sysctl.d/90-ft8ua-harden.conf <<'EOF'
net.ipv4.tcp_syncookies = 1
net.ipv4.conf.all.rp_filter = 1
net.ipv4.conf.default.rp_filter = 1
net.ipv4.conf.all.accept_redirects = 0
net.ipv4.conf.default.accept_redirects = 0
net.ipv6.conf.all.accept_redirects = 0
net.ipv4.conf.all.send_redirects = 0
net.ipv4.conf.all.accept_source_route = 0
net.ipv4.icmp_echo_ignore_broadcasts = 1
net.ipv4.conf.all.log_martians = 1
kernel.kptr_restrict = 2
kernel.dmesg_restrict = 1
fs.protected_hardlinks = 1
fs.protected_symlinks = 1
EOF
sysctl -q --system && ok "мережевий захист ядра увімкнено"

step "6. nginx"
if command -v nginx >/dev/null; then
  echo 'server_tokens off;' > /etc/nginx/conf.d/00-ft8ua-hide-version.conf
  if nginx -t 2>/dev/null; then systemctl reload nginx; ok "версію nginx приховано"; else rm -f /etc/nginx/conf.d/00-ft8ua-hide-version.conf; nginx -t >/dev/null 2>&1 && ok "server_tokens уже задано"; fi
fi

step "7. Перевірка"
echo "  SSH: $(sshd -T 2>/dev/null | grep -E '^(permitrootlogin|passwordauthentication|maxauthtries) ' | tr '\n' ' ')"
command -v ufw >/dev/null && ufw status | sed 's/^/  /'
systemctl is-active --quiet ft8ua-relay && ok "ft8ua-relay працює" || echo "  (ft8ua-relay не встановлено або зупинено)"
echo
echo "Готово. Журнал: $LOG. Резервна копія SSH: $SSHD.bak-$TS"
echo "ПІСЛЯ ЦЬОГО змініть пароль root: passwd"
