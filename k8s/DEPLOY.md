# Ручная выкатка Friendlivery в K3s

При успешном пуше в `main` CI публикует образы с тегом полного SHA коммита и с тегом `latest`. Ручная выкатка выбирает один сервис, проверяет результат CI, находит digest образа в Docker Hub и обновляет Deployment через SSH на управляющем узле. GitHub запускает по одной выкатке за раз.

## 1. Подготовить SSH-доступ

На компьютере создай отдельную пару ключей для GitHub Actions. Для этого ключа оставь парольную фразу пустой, чтобы workflow мог подключаться автоматически.

```powershell
ssh-keygen -t ed25519 -f "$env:USERPROFILE\.ssh\friendlivery-deploy" -C 'friendlivery-github-actions'
```

Скопируй `k8s/deploy-access.yaml` на HOSTKEY как `/root/friendlivery-k8s/deploy-access.yaml`. В существующей административной SSH-сессии на HOSTKEY выполни:

```bash
k3s kubectl apply -f /root/friendlivery-k8s/deploy-access.yaml
id -u friendlivery-deploy >/dev/null 2>&1 || useradd --create-home --shell /bin/bash friendlivery-deploy
install -d -m 700 -o friendlivery-deploy -g friendlivery-deploy /home/friendlivery-deploy/.ssh
touch /home/friendlivery-deploy/.ssh/authorized_keys
chown friendlivery-deploy:friendlivery-deploy /home/friendlivery-deploy/.ssh/authorized_keys
chmod 600 /home/friendlivery-deploy/.ssh/authorized_keys
nano /home/friendlivery-deploy/.ssh/authorized_keys
```

В редакторе добавь строку `restrict ` и сразу после пробела вставь содержимое `friendlivery-deploy.pub`. Сохрани файл. Workflow использует SSH-порт `22`.

В доверенной SSH-сессии HOSTKEY получи строку для `known_hosts`. Впиши тот же адрес, который задашь в `K3S_SSH_HOST`:

```bash
awk -v host='АДРЕС_HOSTKEY' '{print host, $1, $2}' /etc/ssh/ssh_host_ed25519_key.pub
```

## 2. Выдать ограниченный доступ к Kubernetes

Доступ привязан к пользователю `friendlivery-deploy` и семи Deployment в namespace `friendlivery`. Следующие команды выпускают клиентский сертификат на 90 дней и создают отдельный kubeconfig на HOSTKEY. При продлении повтори этот блок. Выполняй его в административной SSH-сессии:

```bash
deploy_home=/home/friendlivery-deploy
kube_dir="$deploy_home/.kube"
install -d -m 700 -o friendlivery-deploy -g friendlivery-deploy "$kube_dir"
umask 077
csr_name="friendlivery-deploy-$(date +%s)"
openssl req -new -newkey rsa:2048 -nodes -subj '/CN=friendlivery-deploy' \
  -keyout "$kube_dir/client.key" -out "$kube_dir/client.csr"

k3s kubectl apply -f - <<EOF
apiVersion: certificates.k8s.io/v1
kind: CertificateSigningRequest
metadata:
  name: $csr_name
spec:
  request: $(base64 -w0 "$kube_dir/client.csr")
  signerName: kubernetes.io/kube-apiserver-client
  expirationSeconds: 7776000
  usages: [client auth]
EOF

k3s kubectl certificate approve "$csr_name"
k3s kubectl wait --for=jsonpath='{.status.certificate}' "csr/$csr_name" --timeout=60s
k3s kubectl get csr "$csr_name" -o jsonpath='{.status.certificate}' | base64 -d > "$kube_dir/client.crt"
k3s kubectl config view --raw --minify -o jsonpath='{.clusters[0].cluster.certificate-authority-data}' \
  | base64 -d > "$kube_dir/server-ca.crt"

k3s kubectl --kubeconfig "$kube_dir/config" config set-cluster friendlivery \
  --server=https://127.0.0.1:6443 --certificate-authority="$kube_dir/server-ca.crt"
k3s kubectl --kubeconfig "$kube_dir/config" config set-credentials friendlivery-deploy \
  --client-key="$kube_dir/client.key" --client-certificate="$kube_dir/client.crt"
k3s kubectl --kubeconfig "$kube_dir/config" config set-context friendlivery \
  --cluster=friendlivery --user=friendlivery-deploy --namespace=friendlivery
k3s kubectl --kubeconfig "$kube_dir/config" config use-context friendlivery
chown friendlivery-deploy:friendlivery-deploy \
  "$kube_dir/config" "$kube_dir/client.key" "$kube_dir/client.crt" "$kube_dir/server-ca.crt"
chmod 600 "$kube_dir/config" "$kube_dir/client.key" "$kube_dir/client.crt" "$kube_dir/server-ca.crt"
```

Проверь права через выделенный kubeconfig. Ожидаемые ответы `yes`, затем `no`:

```bash
sudo -u friendlivery-deploy /usr/local/bin/k3s kubectl --kubeconfig /home/friendlivery-deploy/.kube/config auth can-i patch deployment/delivery-service
sudo -u friendlivery-deploy /usr/local/bin/k3s kubectl --kubeconfig /home/friendlivery-deploy/.kube/config auth can-i get secrets
```

## 3. Настроить GitHub Actions

В репозитории открой **Settings → Environments → New environment** и создай `production`. В **Deployment branches and tags** разреши ветку `main`. Добавь переменную и два секрета окружения:

| Тип | Имя | Значение |
| --- | --- | --- |
| Variable | `K3S_SSH_HOST` | Публичный адрес HOSTKEY |
| Secret | `K3S_SSH_KEY` | Приватный ключ `friendlivery-deploy`, без `.pub` |
| Secret | `K3S_SSH_KNOWN_HOSTS` | Строка `known_hosts` из первого шага |

## 4. Выкатить версию или вернуться к предыдущей

1. Дождись успешного CI после пуша в `main`. Возьми полный SHA из сводки сборки.
2. Открой **Actions → Deploy to K3s → Run workflow**. Выбери ветку `main`, нужный сервис и вставь SHA в `commit_sha`. Для первой проверки выбери `delivery-service`.
3. Проверь шаги запуска. В сводке успешного деплоя будут сервис, SHA и digest образа. Готовность Deployment проверяется через `kubectl rollout status`.

Для отката запусти тот же workflow с SHA предыдущей рабочей сборки. Образ вернётся к выбранной версии. Миграции БД управляются отдельно, поэтому перед откатом проверь совместимость старой версии со схемой. Применение базового `kustomization.yaml` снова выставляет теги из YAML, поэтому обычные обновления образов выполняй через этот workflow.
