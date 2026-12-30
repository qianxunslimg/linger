BUILDER_IMAGE ?= ganlu-android-builder:latest
GRADLE_VOL    ?= ganlu-gradle-cache
APK           ?= dist/ganlu.apk
LAB_SSH       ?= root@10.196.22.239

.PHONY: help builder-image build build-local install-usb install-lab launch-usb launch-lab clean

help:
	@echo "Linger (linger) 构建与调试命令:"
	@echo "  make builder-image  构建本地 Docker Android SDK + Gradle 8.7 镜像"
	@echo "  make build          使用本地 Docker 编译 Jetpack Compose Release APK"
	@echo "  make build-local    使用本机 Android SDK + Gradle 编译"
	@echo "  make install-usb    通过 USB adb 安装到 Android 手机"
	@echo "  make install-lab    无线推送到备用实验机安装（仅用于联调）"
	@echo "  make launch-usb     在 USB 连接的手机上启动 Linger"
	@echo "  make launch-lab     在备用实验机上启动 Linger"
	@echo "  make clean          清理构建产物"

builder-image:
	docker build -t $(BUILDER_IMAGE) -f docker/Dockerfile.android-builder .

build:
	@docker image inspect $(BUILDER_IMAGE) >/dev/null 2>&1 || $(MAKE) builder-image
	docker volume create $(GRADLE_VOL) >/dev/null
	docker run --rm \
		-e GRADLE_USER_HOME=/gradle-cache \
		-v $(GRADLE_VOL):/gradle-cache \
		-v "$$(pwd)":/workspace \
		-w /workspace \
		$(BUILDER_IMAGE) bash scripts/build-apk.sh

build-local:
	bash scripts/build-apk.sh

install-usb:
	adb install -r "$(APK)"

launch-usb:
	adb shell am start -n com.qianxunslimg.ganlu/.MainActivity

install-lab:
	@test -f "$(APK)" || (echo "请先运行 make build 生成 $(APK)" && exit 1)
	scp "$(APK)" $(LAB_SSH):/mnt/sdcard/Download/.ganlu-test.apk
	ssh $(LAB_SSH) 'nsenter -t 1 -m -- /system/bin/sh -c "cp /sdcard/Download/.ganlu-test.apk /data/local/tmp/.ganlu-test.apk && pm install -r /data/local/tmp/.ganlu-test.apk && rm -f /data/local/tmp/.ganlu-test.apk /sdcard/Download/.ganlu-test.apk"'

launch-lab:
	ssh $(LAB_SSH) 'nsenter -t 1 -m -- /system/bin/sh -c "am start -n com.qianxunslimg.ganlu/.MainActivity"'

clean:
	rm -rf build app/build dist
