package app.jarvis.urlapp;

// 버스 위젯(--feed-widget)의 다른 크기 (--feed-sizes 의 4번째, 모양 urlapp_widget_feed4). 그리기·동작은 WidgetProviderFeed 와 같다.
public class WidgetProviderFeed4 extends WidgetProviderFeed {
    @Override
    String kind() {
        return "4";
    }
}
