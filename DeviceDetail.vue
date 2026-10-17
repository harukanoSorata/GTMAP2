<template>
  <div v-loading="loading">
    <el-card style="margin-bottom: 12px">
      <template #header>
        <div class="head">
          <span>{{ device.displayName || device.moduleSn }}</span>
          <el-button size="small" @click="router.back()">返回</el-button>
        </div>
      </template>
      <el-descriptions :column="2" border>
        <el-descriptions-item label="设备ID">{{ device.id }}</el-descriptions-item>
        <el-descriptions-item label="模块SN">{{ device.moduleSn }}</el-descriptions-item>
        <el-descriptions-item label="型号">{{ device.productModel }}</el-descriptions-item>
        <el-descriptions-item label="IMEI">{{ device.moduleImei }}</el-descriptions-item>
        <el-descriptions-item label="固件">{{ device.moduleFw }}</el-descriptions-item>
        <el-descriptions-item label="SIM ICCID(脱敏)">{{ device.simIccidMasked }}</el-descriptions-item>
        <el-descriptions-item label="在线状态">
          <el-tag :type="device.online ? 'success' : 'info'">{{ device.online ? '在线' : '离线' }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="绑定状态">{{ device.bindingStatus }}</el-descriptions-item>
        <el-descriptions-item label="生命周期">{{ device.productionStatus }}</el-descriptions-item>
        <el-descriptions-item label="位置">
          {{ device.latitude }} , {{ device.longitude }}
        </el-descriptions-item>
      </el-descriptions>
      <div style="margin-top: 12px">
        <el-button type="warning" @click="viewIccid">查看完整 ICCID（二次确认）</el-button>
        <el-select v-model="lifecycle" placeholder="变更生命周期" style="width: 160px; margin-left: 8px">
          <el-option v-for="s in lifecycleOptions" :key="s" :label="s" :value="s" />
        </el-select>
        <el-button @click="updateLifecycle">保存生命周期</el-button>
        <el-button type="success" @click="openBind">绑定/共享用户</el-button>
      </div>
    </el-card>

    <el-card style="margin-bottom: 12px">
      <template #header>绑定关系</template>
      <el-table :data="bindings">
        <el-table-column prop="username" label="用户名" />
        <el-table-column prop="phone" label="手机号" />
        <el-table-column prop="role" label="角色" width="100" />
        <el-table-column prop="permission" label="权限" width="130" />
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button size="small" type="danger" @click="unbind(row)">解绑</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card style="margin-bottom: 12px">
      <template #header>快捷操作</template>
      <div class="quick">
        <el-button type="success" @click="quickVehicle('unlock', '解锁')">解锁</el-button>
        <el-button type="warning" @click="quickVehicle('lock', '锁车')">锁车</el-button>
        <el-button :type="powerOn ? 'danger' : 'primary'" @click="togglePower">{{ powerOn ? '下电' : '上电' }}</el-button>
        <el-button @click="quickVehicle('openTrunk', '开启后备箱')">开启后备箱</el-button>
        <el-button @click="quickVehicle('findCar', '寻车')">寻车</el-button>
        <el-button @click="quickCommand('syncLocation', {}, '立即同步位置')">立即同步位置</el-button>
        <el-button type="danger" @click="rebootDevice">重启 TBOX</el-button>
      </div>
    </el-card>
    <el-card>
      <template #header>下发命令</template>
      <div class="cmd">
        <el-select v-model="command.method" style="width: 200px">
          <el-option v-for="m in methods" :key="m" :label="m" :value="m" />
        </el-select>
        <el-input v-model="command.params" placeholder='params JSON，例如 {"action":"unlock"}' style="width: 360px" />
        <el-button type="primary" @click="sendCommand">下发</el-button>
      </div>
    </el-card>

    <el-dialog v-model="bindVisible" title="绑定/共享用户" width="380px">
      <el-form label-width="80px">
        <el-form-item label="手机号"><el-input v-model="bindForm.phone" placeholder="请输入11位手机号" /></el-form-item>
        <el-form-item label="角色">
          <el-select v-model="bindForm.role">
            <el-option label="owner" value="owner" />
            <el-option label="shared" value="shared" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bindVisible = false">取消</el-button>
        <el-button type="primary" @click="doBind">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { request } from '../api/client'

const route = useRoute()
const router = useRouter()
const id = route.params.id as string
const device = ref<any>({})
const bindings = ref<any[]>([])
const loading = ref(false)
const lifecycle = ref('')
const bindVisible = ref(false)
const bindForm = ref({ phone: '', role: 'owner' })
const command = ref({ method: 'syncLocation', params: '{}' })
const powerOn = ref(false)

const lifecycleOptions = ['registered', 'testing', 'ready_to_ship', 'shipped', 'waiting_bind', 'bound', 'repair', 'returned', 'scrapped']
const methods = ['ping', 'getStatus', 'getLocation', 'syncLocation', 'syncDeviceIdentity', 'setLocationInterval', 'setHeartbeatInterval', 'reboot', 'setLock', 'vehicleControl']

async function load() {
  loading.value = true
  try {
    const data = await request<{ device: any; bindings: any[] }>('get', `/api/gt/admin/devices/${id}`)
    device.value = data.device
    bindings.value = data.bindings
    lifecycle.value = data.device.productionStatus
  } catch (e: any) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

async function viewIccid() {
  try {
    await ElMessageBox.confirm('完整 ICCID 属于敏感信息，确认查看？', '二次确认', { type: 'warning' })
    const data = await request<{ simIccidFull: string }>('post', `/api/gt/admin/devices/${id}/identity/full`)
    ElMessageBox.alert(data.simIccidFull || '（空）', '完整 ICCID')
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e.message)
  }
}

async function updateLifecycle() {
  try {
    await request('post', `/api/gt/admin/devices/${id}/lifecycle`, { status: lifecycle.value, remark: '' })
    ElMessage.success('已更新')
    load()
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}

function openBind() {
  bindForm.value = { phone: '', role: 'owner' }
  bindVisible.value = true
}

async function doBind() {
  try {
    const url = bindForm.value.role === 'shared' ? `/api/gt/admin/devices/${id}/share` : `/api/gt/admin/devices/${id}/bind`
    await request('post', url, { phone: bindForm.value.phone, role: bindForm.value.role })
    ElMessage.success('已完成')
    bindVisible.value = false
    load()
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}

async function unbind(row: any) {
  try {
    await request('delete', `/api/gt/admin/devices/${id}/bindings/${row.userId}`)
    ElMessage.success('已解绑')
    load()
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}


async function quickVehicle(templateKey: string, label: string) {
  try {
    const data = await request<any>('post', `/api/gt/admin/devices/${id}/commands`, {
      method: 'vehicleControl',
      params: { protocolProfile: 'gt_tbox_v2', templateKey },
    })
    ElMessage.success(`${label}已下发：${data.commandId}`)
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}

async function quickCommand(method: string, params: Record<string, any>, label: string) {
  try {
    const data = await request<any>('post', `/api/gt/admin/devices/${id}/commands`, { method, params })
    ElMessage.success(`${label}已下发：${data.commandId}`)
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}

async function togglePower() {
  const target = !powerOn.value
  try {
    const data = await request<any>('post', `/api/gt/admin/devices/${id}/commands`, {
      method: 'vehicleControl',
      params: { protocolProfile: 'gt_tbox_v2', templateKey: target ? 'powerOn' : 'powerOff' },
    })
    powerOn.value = target
    ElMessage.success(`已${target ? '上电' : '下电'}：${data.commandId}`)
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}

async function rebootDevice() {
  try {
    await ElMessageBox.confirm('确认重启当前 TBOX？', '二次确认', { type: 'warning' })
    await quickCommand('reboot', {}, '重启 TBOX')
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e.message)
  }
}

async function sendCommand() {
  try {
    let params = {}
    try {
      params = JSON.parse(command.value.params || '{}')
    } catch {
      ElMessage.warning('params 必须是合法 JSON')
      return
    }
    const data = await request<any>('post', `/api/gt/admin/devices/${id}/commands`, { method: command.value.method, params })
    ElMessage.success(`命令已提交：${data.commandId}`)
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}

onMounted(load)
</script>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.cmd {
  display: flex;
  gap: 8px;
}
.quick {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
</style>