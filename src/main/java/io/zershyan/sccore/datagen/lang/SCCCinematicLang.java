package io.zershyan.sccore.datagen.lang;

public final class SCCCinematicLang extends SCCLang {
    private static final String PREFIX = "command.sccore.cg.";

    @Override
    protected void init() {
        add("prepared", "Preparing cinematic session %s.", "正在准备过场，会话：%s。");
        add("stopped", "Stopped cinematic session %s.", "已停止过场，会话：%s。");
        add("not_playing", "No active cinematic session %s.", "没有正在运行的过场会话：%s。");
        add("failed.unavailable", "Cinematic service is unavailable: %s.", "过场服务不可用：%s。");
        add("failed.unknown_scene", "Unknown cinematic: %s.", "找不到过场：%s。");
        add("failed.invalid_request", "Invalid cinematic arguments or role bindings: %s.", "过场参数或角色绑定不正确：%s。");
        add("failed.invalid_participant", "Participant or target is not ready: %s.", "参与者或目标不满足开播条件：%s。");
        add("failed.busy", "Participant is busy or the session limit was reached: %s.", "参与者正忙或场次已达上限：%s。");
        add("failed.missing_channel", "Participant does not support this cinematic protocol: %s.", "参与者不支持此过场协议：%s。");
        add("failed.scene_too_large", "Cinematic presentation is too large: %s.", "过场镜头数据过大：%s。");
        add("failed.outside_stage", "Stage is not loaded or the actor is too far from the first mark: %s.", "场地未加载，或演员离首个位姿点过远：%s。");
        add("end.timeout", "Cinematic cancelled: participants were not ready in time.", "过场已取消：部分参与者未在时限内就绪。");
        add("end.view_lost", "Cinematic stopped: the view is unavailable.", "过场已停止：当前场景无法显示。");
        add("end.participant_lost", "Cinematic stopped: a required participant or target is unavailable.", "过场已停止：必要的参与者或目标已失效。");
        add("end.actor_blocked", "Cinematic stopped: the actor could not follow the path.", "过场已停止：演员无法按轨道走位。");
        add("end.skipped", "Cinematic skipped.", "已跳过过场。");
        add("skip.unavailable", "You cannot skip this cinematic, or your vote was already counted.", "当前无法跳过过场，或你的票已计入。");
        add("skip.votes", "Skip votes: %s / %s", "跳过投票：%s / %s");
        add("control.applied", "Updated cinematic session %s.", "已更新过场会话：%s。");
        add("control.not_found", "No active cinematic session %s.", "没有正在运行的过场会话：%s。");
        add("control.wrong_phase", "Cinematic session %s has not started.", "过场会话尚未开始：%s。");
        add("control.out_of_range", "Playback value is outside the range for %s.", "播控数值超出会话范围：%s。");
        add("control.outside_stage", "The target stage for %s is not safe or loaded.", "目标舞台不安全或未加载：%s。");
        add("control.busy", "Cinematic session %s is updating.", "过场会话正在更新：%s。");
        add("status", "%s: %s, tick %s, %sx, viewers: %s", "%s：%s，第 %s 刻，%s 倍速，观众 %s 人");
        add("phase.preparing", "preparing", "准备中");
        add("phase.scheduled", "scheduled", "等待开播");
        add("phase.playing", "playing", "播放中");
        add("phase.paused", "paused", "已暂停");
        addFinalEntry("key.sccore.cg.skip", "Skip cinematic", "跳过过场");
        addFinalEntry("cinematic.sccore.stage.opening", "The stage is set.", "演出即将开始。");
        addFinalEntry("cinematic.sccore.stage.cut", "A different point of view.", "换个角度，看同一场演出。");
        addFinalEntry("key.sccore.cg.editor_return", "Return to cinematic editor", "返回过场编辑器");
        editorControls();
        editorProperties();
    }

    private void editorControls() {
        editor("title", "Cinematic editor", "过场编辑器");
        editor("hint", "Select a track or drag a single scene JSON here.", "选择轨道，或拖入单个场景 JSON。");
        editor("hint.keys", "Ctrl+wheel: zoom · Shift+wheel: pan · F: frame · G: camera key · B: stage", "Ctrl+滚轮缩放 · Shift+滚轮平移 · F 取景 · G 采镜头 · B 设置舞台");
        editor("button.new", "New", "新建");
        editor("button.duplicate", "Duplicate", "复制");
        editor("button.import", "Import", "导入");
        editor("button.export", "Export", "导出");
        editor("button.publish", "Publish", "发布");
        editor("button.catalog", "Scenes", "目录");
        editor("button.close", "Close", "关闭");
        editor("button.add", "Add", "新增");
        editor("button.properties", "Properties", "属性");
        editor("button.delete", "Delete", "删除");
        editor("button.undo", "Undo", "撤销");
        editor("button.redo", "Redo", "重做");
        editor("button.preview", "Preview", "预览");
        editor("button.preview_play", "Play test", "试播");
        editor("button.first", "First", "首页");
        editor("button.next", "Next", "下一页");
        editor("button.add_track", "Add track", "新增轨道");
        editor("button.apply", "Apply", "应用");
        editor("button.back", "Back", "返回");
        editor("button.play", "Play", "播放");
        editor("button.pause", "Pause", "暂停");
        editor("button.capture_anchor", "Use standing position", "使用当前站位");
        editor("document.title", "%s%s · v%s", "%s%s · v%s");
        editor("document.tick", "%s / %s ticks · %s%% · %s", "%s / %s 刻 · %s%% · %s");
        editor("document.loaded", "Opened %s.", "已打开 %s。");
        editor("document.source", "Source: %s", "来源：%s");
        editor("document.changed", "Draft updated.", "已更新草稿。");
        editor("document.select_item", "Select a timeline item to edit its properties.", "请选择时间轴条目再编辑属性。");
        editor("document.copied", "Copied timeline item. Ctrl+V pastes it.", "已复制时间轴条目，Ctrl+V 粘贴。");
        editor("document.error", "Invalid edit: %s", "无法应用：%s");
        editor("document.drop", "Drop one JSON, or use Ctrl+Shift+V to import from clipboard.", "拖入单个 JSON，或按 Ctrl+Shift+V 从剪贴板导入。");
        editor("document.exported", "Exported %s. Ctrl+Shift+C copies the JSON.", "已导出 %s。Ctrl+Shift+C 也可复制 JSON。");
        editor("document.clipboard_exported", "Copied scene JSON to clipboard.", "已将场景 JSON 复制到剪贴板。");
        editor("discard.title", "Discard unsaved changes?", "放弃未保存的更改？");
        editor("discard.body", "Export or publish the draft before leaving if you want to keep your changes.", "如需保留修改，请先导出或发布草稿。");
        editor("publish.title", "Publish and reload", "发布并热重载");
        editor("publish.body", "Publish %s to the world's managed pack and enable that pack if needed? Only the managed pack is writable.", "将 %s 发布到当前世界的托管数据包，并在首次发布时启用该包？仅托管包可写。");
        editor("result.ok", "Published and reloaded %s.", "已发布并热重载 %s。");
        editor("result.upload_ready", "Uploading scene…", "正在上传场景…");
        editor("result.denied", "Cinematic editor authorization is unavailable or was revoked.", "没有过场编辑权限，或授权已被撤销。");
        editor("result.invalid", "The scene or request is invalid, incomplete, or expired.", "场景或请求无效、不完整或已过期。");
        editor("result.not_found", "Scene not found: %s.", "找不到场景：%s。");
        editor("result.conflict", "The source is read-only or has changed. Reload it or publish under a new ID.", "来源只读或版本已变更，请重新读取，或使用新 ID 发布。");
        editor("result.too_large", "Scene is too large: %s.", "场景太大：%s。");
        editor("result.busy", "The editor or publisher is busy.", "编辑器或发布服务正忙。");
        editor("result.enable_required", "Confirm enabling the managed data pack before publishing.", "发布前须明确启用托管数据包。");
        editor("result.reload_failed", "Reload failed; the previous version was restored.", "重载失败，已恢复原版本。");
        editor("result.io_failed", "The managed pack could not be written or restored. Check the server log.", "托管包写入或恢复失败，请检查服务端日志。");
        editor("preview.title", "Private preview", "私有预览");
        editor("preview.tick", "%s / %s ticks", "%s / %s 刻");
        editor("preview.unavailable", "Preview stopped: required target or stage unavailable, or a live cinematic is active.", "无法预览：目标或场地未加载，或有正式过场正在播放。");
        editor("capture.title", "Preview stage and role bindings", "预览舞台与角色绑定");
        editor("capture.hint", "Position the view, then press %s to return to the editor.", "调整站位和视角后，按 %s 返回编辑器。");
        editor("capture.saved", "Preview stage updated (local only).", "已更新预览舞台，仅本地有效。");
        editor("capture.role_required", "Select a role defined in the scene.", "请选择场景中已有的角色。");
        editor("capture.action.anchor", "Set anchor", "设置锚点");
        editor("capture.action.bind", "Bind targeted entity (or self)", "绑定准星实体（未选中则绑定自己）");
        editor("capture.action.mark", "Set marker (blank uses crosshair)", "设置标记（留空取准星位置）");
        editor("capture.action.clear", "Clear role binding", "清除角色绑定");
    }

    private void editorProperties() {
        editor("kind.scene", "Scene", "场景");
        editor("kind.camera", "Camera cuts", "镜头分镜");
        editor("kind.shot", "Shot", "分镜");
        editor("kind.camera_key", "Camera key", "镜头关键帧");
        editor("kind.player_pose", "Player pose", "玩家位姿");
        editor("kind.player_animation", "Player motion", "玩家动作");
        editor("kind.pose_key", "Pose key", "位姿关键帧");
        editor("kind.clip", "Motion clip", "动作片段");
        editor("kind.npc", "NPC pose", "NPC 位姿");
        editor("kind.npc_key", "NPC key", "NPC 关键帧");
        editor("kind.npc_action", "NPC action", "NPC 动作");
        editor("kind.virtual", "Virtual actor", "虚拟替身");
        editor("kind.events", "Events", "事件轨道");
        editor("kind.event", "Event", "事件");
        editor("kind.visuals", "Presentation", "观众表现");
        editor("kind.overlay", "Overlay", "转场");
        editor("kind.subtitle", "Subtitle", "字幕");
        editor("kind.shake", "Shake", "抖动");
        editor("kind.sound", "Sound", "声音");
        editor("kind.particles", "Particles", "粒子");
        editor("kind.environment", "Environment", "环境");
        editor("field.id", "Scene ID", "场景 ID");
        editor("field.duration_ticks", "Duration (ticks)", "时长（刻）");
        editor("field.options.hide_hud", "Hide HUD", "隐藏 HUD");
        editor("field.options.hide_hand", "Hide hand", "隐藏手部");
        editor("field.options.restore_actor_pose", "Restore actor pose", "恢复演员位姿");
        editor("field.options.skip", "Skip mode", "跳过规则");
        editor("field.start", "Start tick", "起始刻");
        editor("field.end", "End tick", "结束刻");
        editor("field.tick", "Tick", "时间（刻）");
        editor("field.space.kind", "Coordinate space", "坐标系");
        editor("field.space.role", "Space role", "坐标系角色");
        editor("field.interpolation", "Interpolation", "插值");
        editor("field.easing", "Easing", "缓动");
        editor("field.aim.point", "Look-at point", "注视坐标");
        editor("field.aim.role", "Look-at role", "注视角色");
        editor("field.aim.relative_to_scene", "Scene-relative look-at", "注视点相对场景");
        editor("field.position", "Position (x, y, z)", "坐标（x, y, z）");
        editor("field.yaw", "Yaw", "偏航角");
        editor("field.pitch", "Pitch", "俯仰角／音调");
        editor("field.roll", "Roll", "翻滚角");
        editor("field.fov", "Field of view", "视场角");
        editor("field.role", "Role", "角色名");
        editor("field.animation", "Motion ID", "动画 ID");
        editor("field.freeze_ai", "Freeze AI", "冻结 AI");
        editor("field.head_yaw", "Head yaw", "头部偏航角");
        editor("field.stance", "Stance", "姿态");
        editor("field.action", "Action ID", "动作 ID");
        editor("field.optional", "Optional action", "可选动作");
        editor("field.model", "Model", "模型");
        editor("field.event", "Event ID", "事件 ID");
        editor("field.letterbox", "Letterbox", "黑边比例");
        editor("field.fade", "Fade", "淡入淡出");
        editor("field.text", "Subtitle text", "字幕内容");
        editor("field.translate", "Translation key", "使用翻译键");
        editor("field.degrees", "Shake angle", "抖动角度");
        editor("field.cycles_per_second", "Cycles per second", "每秒频率");
        editor("field.sound", "Sound ID", "声音 ID");
        editor("field.volume", "Volume", "音量");
        editor("field.particle", "Particle ID", "粒子 ID");
        editor("field.velocity", "Velocity (x, y, z)", "速度（x, y, z）");
        editor("field.count", "Count", "数量");
        editor("field.spread", "Spread", "扩散范围");
        editor("field.day_time", "Time of day", "天色时间");
        editor("field.rain", "Rain strength", "降雨强度");
        editor("field.thunder", "Thunder strength", "雷暴强度");
        editor("field.fog_color", "Fog color (RGB integer)", "雾色（RGB 整数）");
        editor("field.fog_distance", "Fog distance", "雾距");
        editor("field.preview_action", "Stage action", "预览操作");
        editor("field.preview_origin", "Anchor (x, y, z)", "锚点（x, y, z）");
        editor("field.preview_yaw", "Anchor yaw", "锚点朝向");
        editor("field.preview_point", "Marker (x, y, z)", "标记（x, y, z）");
    }

    private void editor(String key, String enUs, String zhCn) {
        addFinalEntry("cinematic.sccore.editor." + key, enUs, zhCn);
    }

    private void add(String key, String enUs, String zhCn) {
        addFinalEntry(PREFIX + key, enUs, zhCn);
    }
}
