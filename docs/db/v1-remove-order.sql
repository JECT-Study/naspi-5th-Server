-- v1 order·bot 모듈 삭제에 따른 DB 변경 (PostgreSQL)
--
-- ddl-auto: update 는 컬럼·테이블을 지우지 않고, 남은 NOT NULL 컬럼은 새 코드의 저장을 실패하게 한다.
-- 그래서 새 버전을 띄우기 전에 이 파일을 한 번 실행한다.
--
-- 순서
--   1. 진행 중인 리그가 모두 끝나고 결과 집계까지 저장됐는지 확인한다. 아래 두 값이 모두 0이어야 한다.
--        select count(*) from league where status = 'STARTED';
--        select count(*) from league l where l.status = 'ENDED'
--            and not exists (select 1 from league_result r where r.league_id = l.id);
--   2. DB를 백업한다. orders, bot_quote 의 데이터는 이 파일로 지워지고 되돌릴 수 없다.
--   3. 이전 버전 서버를 모두 내린다.
--   4. 이 파일을 실행한다 (psql -v ON_ERROR_STOP=1 -f v1-remove-order.sql). 중간에 실패하면 전부 되돌아간다.
--   5. 새 버전 서버를 띄운다.
--
-- 기존 체결의 변환
--   이전에는 체결 1건이 매수자·매도자를 함께 담은 한 행이었다. 새 구조는 한 행이 주문자 한 명의 매수 또는 매도이므로
--   매수자 행과 매도자 행 두 개로 나눈다. 매수자 행은 기존 id 를 그대로 쓰고, 매도자 행은 새 id 를 받는다.
--   요청 ID가 없던 체결이므로 request_id 는 비워 둔다. 유동성 봇의 체결도 봇 플레이어의 행으로 남는다.
--   체결 수량의 합은 기존의 두 배가 된다. 종목의 일별 거래량(stock_daily_price.volume)은 따로 저장돼 있어 바뀌지 않고,
--   차트는 진행 중인 리그에서만 조회하므로 1번을 지키면 영향이 없다.

BEGIN;

LOCK TABLE trade IN ACCESS EXCLUSIVE MODE;

CREATE TEMP TABLE trade_before ON COMMIT DROP AS
SELECT count(*) AS trades FROM trade;

-- 1. trade: 주문자 한 명 기준으로 바꾼다
ALTER TABLE trade
    ADD COLUMN player_id bigint,
    ADD COLUMN side varchar(4) CONSTRAINT trade_side_check CHECK (side IN ('BUY', 'SELL')),
    ADD COLUMN request_id varchar(64);

ALTER TABLE trade
    ALTER COLUMN buyer_player_id DROP NOT NULL,
    ALTER COLUMN seller_player_id DROP NOT NULL,
    ALTER COLUMN buy_order_id DROP NOT NULL,
    ALTER COLUMN sell_order_id DROP NOT NULL;

INSERT INTO trade (league_id, player_id, stock_id, trading_day, side, price, quantity, amount,
                   executed_at)
SELECT league_id, seller_player_id, stock_id, trading_day, 'SELL', price, quantity, amount,
       executed_at
FROM trade
ORDER BY id;

UPDATE trade
SET player_id = buyer_player_id,
    side = 'BUY'
WHERE side IS NULL;

-- 체결마다 매수·매도 행이 하나씩 생겼는지 확인한다. 다르면 전부 되돌린다
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM trade_before b
        WHERE b.trades <> (SELECT count(*) FROM trade WHERE side = 'BUY')
           OR b.trades <> (SELECT count(*) FROM trade WHERE side = 'SELL')
    ) THEN
        RAISE EXCEPTION '변환한 체결 수가 기존과 다릅니다';
    END IF;
END
$$;

-- 컬럼을 지우면 그 컬럼을 쓰는 인덱스(idx_trade_buy_order, idx_trade_sell_order)도 함께 지워진다
ALTER TABLE trade
    ALTER COLUMN player_id SET NOT NULL,
    ALTER COLUMN side SET NOT NULL,
    DROP COLUMN buyer_player_id,
    DROP COLUMN seller_player_id,
    DROP COLUMN buy_order_id,
    DROP COLUMN sell_order_id,
    ADD CONSTRAINT uk_trade_player_request UNIQUE (player_id, request_id);

DROP INDEX IF EXISTS idx_trade_stock_day;
CREATE INDEX idx_trade_player_executed ON trade (player_id, executed_at, id);
CREATE INDEX IF NOT EXISTS idx_trade_stock_executed ON trade (stock_id, executed_at, id);

-- 2. 주문과 봇 호가
DROP TABLE orders;
DROP TABLE IF EXISTS bot_quote;

-- 3. 예약 자산. 예약분은 deposit, quantity 에 이미 포함돼 있으므로 옮길 값이 없다
ALTER TABLE account DROP COLUMN reserved_deposit;
ALTER TABLE holding DROP COLUMN reserved_quantity;

-- 4. 상·하한가
ALTER TABLE stock_daily_price
    DROP COLUMN upper_limit_price,
    DROP COLUMN lower_limit_price;

COMMIT;
