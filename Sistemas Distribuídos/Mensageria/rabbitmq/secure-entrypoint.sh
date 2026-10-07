#!/usr/bin/env bash
set -euo pipefail

rabbitmq-server &
rabbit_pid=$!

for attempt in $(seq 1 60); do
  if rabbitmqctl status >/dev/null 2>&1; then
    break
  fi
  if [ "$attempt" -eq 60 ]; then
    echo "RabbitMQ did not become ready in time" >&2
    exit 1
  fi
  sleep 1
done

app_user="${RABBITMQ_APP_USERNAME}"
app_password="${RABBITMQ_APP_PASSWORD}"
admin_user="${RABBITMQ_MANAGEMENT_USERNAME}"
admin_password="${RABBITMQ_MANAGEMENT_PASSWORD}"
vhost="${RABBITMQ_VHOST}"

rabbitmqctl add_vhost "$vhost" >/dev/null 2>&1 || true

if rabbitmqctl list_users | awk '{print $1}' | grep -Fxq "$app_user"; then
  rabbitmqctl change_password "$app_user" "$app_password" >/dev/null
else
  rabbitmqctl add_user "$app_user" "$app_password" >/dev/null
fi
rabbitmqctl set_user_tags "$app_user" >/dev/null
rabbitmqctl set_permissions -p "$vhost" "$app_user" '.*' '.*' '.*' >/dev/null

if rabbitmqctl list_users | awk '{print $1}' | grep -Fxq "$admin_user"; then
  rabbitmqctl change_password "$admin_user" "$admin_password" >/dev/null
else
  rabbitmqctl add_user "$admin_user" "$admin_password" >/dev/null
fi
rabbitmqctl set_user_tags "$admin_user" administrator >/dev/null
rabbitmqctl set_permissions -p "$vhost" "$admin_user" '.*' '.*' '.*' >/dev/null

rabbitmqctl delete_user guest >/dev/null 2>&1 || true
if [ "$app_user" != "mensageria" ] && [ "$admin_user" != "mensageria" ]; then
  rabbitmqctl delete_user mensageria >/dev/null 2>&1 || true
fi

wait "$rabbit_pid"
