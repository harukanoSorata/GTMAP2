<template>
  <el-card>
    <div class="toolbar">
      <el-input v-model="search" placeholder="搜索用户名或手机号" style="width: 240px" @keyup.enter="load" clearable />
      <el-button type="primary" @click="load">查询</el-button>
      <el-button type="success" @click="openCreate">新建用户</el-button>
    </div>
    <el-table :data="items" v-loading="loading">
      <el-table-column prop="username" label="用户名" />
      <el-table-column prop="phone" label="手机号" />
      <el-table-column prop="status" label="状态" width="100">
        <template #default="{ row }">
          <el-tag :type="row.status === 'active' ? 'success' : 'danger'">{{ row.status }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="ownedDeviceCount" label="拥有设备" width="100" />
      <el-table-column prop="sharedDeviceCount" label="共享设备" width="100" />
      <el-table-column label="操作" width="300">
        <template #default="{ row }">
          <el-button size="small" @click="toggle(row)">
            {{ row.status === 'active' ? '禁用' : '启用' }}
          </el-button>
          <el-button size="small" @click="openReset(row)">重置密码</el-button>
          <el-button size="small" type="danger" @click="remove(row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      style="margin-top: 12px"
      layout="total, prev, pager, next"
      :total="total"
      :page-size="limit"
      @current-change="(p) => { offset = (p - 1) * limit; load() }"
    />

    <el-dialog v-model="createVisible" title="新建用户" width="420px">
      <el-form label-width="80px">
        <el-form-item label="用户名"><el-input v-model="form.username" /></el-form-item>
        <el-form-item label="手机号"><el-input v-model="form.phone" /></el-form-item>
        <el-form-item label="密码"><el-input v-model="form.password" type="password" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" @click="create">确定</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="resetVisible" title="重置密码" width="360px">
      <el-input v-model="resetPassword" type="password" placeholder="新密码（至少8位）" />
      <template #footer>
        <el-button @click="resetVisible = false">取消</el-button>
        <el-button type="primary" @click="doReset">确定</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { request } from '../api/client'

const items = ref<any[]>([])
const total = ref(0)
const limit = 20
const offset = ref(0)
const search = ref('')
const loading = ref(false)
const createVisible = ref(false)
const resetVisible = ref(false)
const resetPassword = ref('')
const resetId = ref('')
const form = ref({ username: '', phone: '', password: '' })

async function load() {
  loading.value = true
  try {
    const data = await request<{ total: number; items: any[] }>('get', `/api/gt/admin/users?search=${encodeURIComponent(search.value)}&limit=${limit}&offset=${offset.value}`)
    items.value = data.items
    total.value = data.total
  } catch (e: any) {
    ElMessage.error(e.message)
  } finally {
    loading.value = false
  }
}

function openCreate() {
  form.value = { username: '', phone: '', password: '' }
  createVisible.value = true
}

async function create() {
  try {
    await request('post', '/api/gt/admin/users', form.value)
    ElMessage.success('已创建')
    createVisible.value = false
    load()
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}

async function toggle(row: any) {
  try {
    await request('post', `/api/gt/admin/users/${row.id}/${row.status === 'active' ? 'disable' : 'enable'}`)
    ElMessage.success('已更新')
    load()
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}

function openReset(row: any) {
  resetId.value = row.id
  resetPassword.value = ''
  resetVisible.value = true
}

async function doReset() {
  try {
    await request('post', `/api/gt/admin/users/${resetId.value}/reset-password`, { password: resetPassword.value })
    ElMessage.success('已重置')
    resetVisible.value = false
  } catch (e: any) {
    ElMessage.error(e.message)
  }
}

async function remove(row: any) {
  try {
    await ElMessageBox.confirm('删除用户会释放其所有设备绑定且不可恢复，确认删除？', '提示', { type: 'warning' })
    await request('delete', `/api/gt/admin/users/${row.id}`)
    ElMessage.success('已删除')
    load()
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e.message)
  }
}

onMounted(load)
</script>

<style scoped>
.toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
</style>
