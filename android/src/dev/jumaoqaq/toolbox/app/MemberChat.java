package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/** 管理员在成员管理里发起的用户会话：管理员先发，用户侧才出现“回复管理员”。 */
public class MemberChat {

    public static View build(final Activity a, final long uid, final String name) {
        final LinearLayout root = Ui.column(a);
        root.setBackgroundColor(Ui.PAGE_BG);

        final LinearLayout list = Ui.column(a);
        final ScrollView sv = Ui.scroll(a, list);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final LinearLayout bar = Ui.row(a);
        bar.setBackgroundColor(Ui.CARD_BG);
        bar.setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 10));
        final EditText input = Ui.input(a, "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setHint("输入消息...");
        input.setMinLines(1);
        input.setMaxLines(4);
        bar.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView send = Ui.button(a, "发送", Ui.BRAND);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.dp(a, 8);
        bar.addView(send, slp);
        root.addView(bar);

        final Runnable[] load = new Runnable[1];
        load[0] = new Runnable() {
            @Override
            public void run() {
                Net.call("GET", "/api/users/" + uid + "/messages", null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        render(a, list, sv, name, json);
                    }

                    @Override
                    public void fail(final String msg) {
                        list.removeAllViews();
                        list.addView(Ui.failBox(a, msg, new Runnable() {
                            @Override
                            public void run() {
                                load[0].run();
                            }
                        }));
                    }
                });
            }
        };

        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String text = input.getText().toString().trim();
                if (text.length() == 0) {
                    Ui.toast(a, "先输入消息");
                    return;
                }
                send.setEnabled(false);
                Net.call("POST", "/api/users/" + uid + "/messages",
                        "{\"body\":\"" + Account.esc(text) + "\"}", Account.token(a), new Net.Cb() {
                            @Override
                            public void ok(Object json) {
                                input.setText("");
                                send.setEnabled(true);
                                load[0].run();
                            }

                            @Override
                            public void fail(String msg) {
                                send.setEnabled(true);
                                Ui.toast(a, msg);
                            }
                        });
            }
        });

        load[0].run();
        return root;
    }

    private static void render(Activity a, LinearLayout list, ScrollView sv,
                               String userName, Object json) {
        list.removeAllViews();
        List<Object> ms = Net.Json.arr(Net.Json.obj(json), "messages");
        if (ms.isEmpty()) {
            TextView empty = Ui.tv(a, "还没有消息，发一条开始", 13, Ui.TEXT_HINT, false);
            empty.setPadding(0, Ui.dp(a, 30), 0, Ui.dp(a, 30));
            list.addView(empty);
            return;
        }
        for (int i = 0; i < ms.size(); i++) {
            Map<String, Object> m = Net.Json.obj(ms.get(i));
            boolean admin = Net.Json.num(m, "from_admin", 0) == 1;
            long at = (long) Net.Json.num(m, "created_at", 0);
            LinearLayout card = Ui.card(a);
            card.addView(Ui.tv(a, (admin ? "管理员" : userName) + " · " + EvalPage.ago(at),
                    11.5f, Ui.TEXT_HINT, false));
            TextView body = Ui.tv(a, Net.Json.str(m, "body", ""), 13.5f, Ui.TEXT_SUB, false);
            body.setLineSpacing(Ui.dp(a, 3), 1f);
            body.setPadding(0, Ui.dp(a, 6), 0, 0);
            body.setTextIsSelectable(true);
            card.addView(body);
            list.addView(card);
        }
        sv.post(new Runnable() {
            @Override
            public void run() {
                sv.fullScroll(View.FOCUS_DOWN);
            }
        });
    }
}
