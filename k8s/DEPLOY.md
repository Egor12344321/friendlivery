# Ручная выкатка Friendlivery в K3s

При успешном пуше в `main` CI публикует образы с тегом полного SHA коммита и с тегом `latest`. Ручная выкатка выбирает один сервис, проверяет результат CI, находит digest образа в Docker Hub и обновляет Deployment через SSH на управляющем узле. GitHub запускает по одной выкатке за раз.

## Выкатить версию или вернуться к предыдущей

1. Дождись успешного CI после пуша в `main` и скопируй полный SHA из сводки сборки.
2. Открой **Actions → Deploy to K3s → Run workflow**. Выбери `main`, нужный сервис и вставь SHA в `commit_sha`. Для первой проверки выбери `delivery-service`.
3. Проверь три шага **Check that CI passed**, **Find the published Docker image** и **Deploy image and wait for readiness**. В сводке успешного запуска появятся сервис, SHA и digest образа.

Для отката запусти тот же workflow с SHA предыдущей рабочей сборки. Перед откатом проверь совместимость старой версии со схемой БД. Базовый `kustomization.yaml` выставляет теги из YAML, поэтому обычные обновления образов выполняй через этот workflow.

## Включить Jaeger

Для проверки трасс есть отдельный набор манифестов `k8s/observability`. Jaeger принимает OTLP внутри кластера. Он хранит до 500 трасс в памяти и теряет их при перезапуске. Для новых трасс приложения используют выборку 10%. Jaeger запрашивает 64 МиБ памяти и имеет лимит 192 МиБ.

Сначала выложи через workflow образы `delivery-service` и `api-gateway` с поддержкой OTLP. Затем на управляющем узле из корня репозитория запусти Jaeger и подключи к нему сервисы по одному. Команды `set env` сохраняют текущие образы приложений.

```bash
k3s kubectl apply -k k8s/observability
k3s kubectl -n friendlivery rollout status deployment/jaeger
k3s kubectl -n friendlivery set env deployment/delivery-service --from=configmap/friendlivery-tracing
k3s kubectl -n friendlivery rollout status deployment/delivery-service
k3s kubectl -n friendlivery set env deployment/api-gateway --from=configmap/friendlivery-tracing
k3s kubectl -n friendlivery rollout status deployment/api-gateway
```

Для доступа к интерфейсу запусти `kubectl -n friendlivery port-forward svc/jaeger 16686:16686` на машине с доступом к API кластера. В Jaeger по адресу `http://localhost:16686` выбери сервис `api-gateway` и найди трассу запроса к `/api/deliveries`. При выборке 10% может понадобиться несколько запросов.

После проверки этой цепочки можно подключить `auth-service`, `chat-service`, `flight-service`, `payment-service` и `notifications-service`. Для каждого сначала выложи образ с поддержкой OTLP, затем повтори `set env` и дождись готовности через `rollout status`, подставив имя сервиса.

Чтобы поменять адрес приёмника или долю трасс, обнови `tracing-config.yaml`, повтори `apply -k` и перезапусти подключённые приложения по очереди. Новые pod'ы прочитают обновлённый ConfigMap при запуске.

## Разовая настройка доступа

### 1. Подготовить SSH-доступ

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

### 2. Выдать ограниченный доступ к Kubernetes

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

### 3. Настроить GitHub Actions

В репозитории открой **Settings → Environments → New environment** и создай `production`. В **Deployment branches and tags** разреши ветку `main`. Добавь переменную и два секрета окружения:

| Тип | Имя | Значение |
| --- | --- | --- |
| Variable | `K3S_SSH_HOST` | Публичный адрес HOSTKEY |
| Secret | `K3S_SSH_KEY` | Приватный ключ `friendlivery-deploy`, без `.pub` |
| Secret | `K3S_SSH_KNOWN_HOSTS` | Строка `known_hosts` из первого шага |
