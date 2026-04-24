-- 扣减 Redis 库存并检查用户是否重复参与的 Lua 脚本
-- KEYS[1]: 库存 key (seckill:stock:{activityId})
-- KEYS[2]: 用户参与记录 key (seckill:user:{activityId}:{userId})
-- ARGV[1]: 购买数量
-- 返回值: 0=成功, 1=库存不足, 2=用户已参与

local stock_key = KEYS[1]
local user_key = KEYS[2]
local quantity = tonumber(ARGV[1])

-- 检查用户是否已参与
local participated = redis.call('EXISTS', user_key)
if participated == 1 then
    return 2
end

-- 检查并扣减库存
local stock = tonumber(redis.call('GET', stock_key))
if stock == nil or stock < quantity then
    return 1
end

redis.call('DECRBY', stock_key, quantity)
-- 记录用户参与，30天过期
redis.call('SETEX', user_key, 2592000, 1)

return 0
